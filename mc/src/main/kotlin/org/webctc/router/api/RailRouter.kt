package org.webctc.router.api

import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import jp.ngt.rtm.rail.TileEntityLargeRailCore
import jp.ngt.rtm.rail.TileEntityLargeRailSwitchCore
import jp.ngt.rtm.rail.util.RailMap
import jp.ngt.rtm.rail.util.RailMapSwitch
import jp.ngt.rtm.rail.util.RailPosition
import net.minecraft.util.Mth
import org.webctc.WebCTCCore
import org.webctc.cache.rail.RailCacheData
import org.webctc.cache.toDataClass
import org.webctc.common.types.PosInt
import org.webctc.common.types.rail.*
import org.webctc.common.types.toPosInt
import org.webctc.openapi.OpenApiRoute
import org.webctc.router.WebCTCRouter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class RailRouter : WebCTCRouter() {
    companion object {
        val connections = CopyOnWriteArrayList<Connection>()
    }

    override fun install(application: Route): Route.() -> Unit = {
        @OpenApiRoute(summary = "List cached rails", response = LargeRailData::class, responseList = true)
        get {
            call.respond(RailCacheData.railMapSnapshot.values)
        }
        @OpenApiRoute(summary = "Get a rail by block position", response = LargeRailData::class, query = "x,y,z")
        get("/rail") {
            val x = call.request.queryParameters["x"]?.toIntOrNull()
            val y = call.request.queryParameters["y"]?.toIntOrNull()
            val z = call.request.queryParameters["z"]?.toIntOrNull()
            val rail = if (x != null && y != null && z != null) {
                RailCacheData.railMapSnapshot[PosInt(x, y, z)]
            } else null
            if (rail == null) {
                call.respond(HttpStatusCode.NotFound)
            } else {
                call.respond(rail)
            }
        }
        @OpenApiRoute(summary = "Subscribe to rail updates")
        webSocket("/ws") {
            val thisConnection = Connection(this)
            try {
                connections += thisConnection
                for (frame in incoming) {
                }
            } catch (e: Exception) {
                WebCTCCore.LOGGER.warn(e.message)
            }
            connections -= thisConnection
        }
    }
}

fun TileEntityLargeRailCore.toData(): LargeRailData {
    return LargeRailData(
        this.startPoint.toPosInt(),
        this.isTrainOnRail,
        this.getRailMaps(),
        this.isTurning()
    )
}

fun TileEntityLargeRailCore.isTurning(): Boolean {
    return (this as? TileEntityLargeRailSwitchCore)?.switch?.points?.any {
        // RTMR: a point set through RTMR's switch API (forcedReversed) follows that instead of the redstone input
        val reversed = it.forcedReversed ?: it.rpRoot.checkRSInput(this.world)
        !(it.movement == 0.toFloat() && !reversed ||
                it.movement == 1.toFloat() && reversed)
    } == true
}

fun TileEntityLargeRailCore.getRailMaps(): List<IRailMapData> {
    if (this is TileEntityLargeRailSwitchCore) {
        this.switch.onBlockChanged(world)
        // RTMR: points set through RTMR's switch API override the redstone state of their rail maps (as RTMR's own
        // TileEntityLargeRailSwitchCore#onBlockChanged does, without its client packet)
        this.switch.points?.forEach {
            val reversed = it?.forcedReversed ?: return@forEach
            if (it.branchDir == jp.ngt.rtm.rail.util.RailDir.NONE) return@forEach
            it.rmMain.setState(!reversed)
            it.rmBranch.setState(reversed)
        }
    }
    return this.allRailMaps.map { it!!.toData() }
}

private val isOpenField = RailMapSwitch::class.java.getDeclaredField("isOpen").apply {
    isAccessible = true
}

fun RailMap.toData(): IRailMapData {
    return if (this is RailMapSwitch) this.toData()
    else RailMapData(
        this.startRP.toDataClass(),
        this.endRP.toDataClass(),
        this.length,
        NeighborPos(
            this.startRP.getNeighborPosData(),
            this.endRP.getNeighborPosData()
        ),
    )
}

fun RailMapSwitch.toData(): IRailMapData {
    return RailMapSwitchData(
        this.startRP.toDataClass(),
        this.endRP.toDataClass(),
        this.length,
        NeighborPos(
            this.startRP.getNeighborPosData(),
            this.endRP.getNeighborPosData()
        ),
        !isOpenField[this].toString().toBoolean()
    )
}

fun RailPosition.getNeighborPosData(): PosInt {
    return PosInt(
        Mth.floor(this.posX + RailPosition.REVISION[this.direction.toInt()][0]),
        this.blockY,
        Mth.floor(this.posZ + RailPosition.REVISION[this.direction.toInt()][1])
    )
}

class Connection(val session: WebSocketServerSession) {
    companion object {
        var lastId = AtomicInteger(0)
    }

    val name = "user${lastId.getAndIncrement()}"
}
