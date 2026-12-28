package org.webctc.router.api

import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import jp.ngt.rtm.rail.TileEntityLargeRailCore
import jp.ngt.rtm.rail.TileEntityLargeRailSwitchCore
import jp.ngt.rtm.rail.util.RailMap
import jp.ngt.rtm.rail.util.RailDir
import jp.ngt.rtm.rail.util.RailMapSwitch
import jp.ngt.rtm.rail.util.RailPosition
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.level.ChunkPos
import org.webctc.WebCTCCore
import org.webctc.cache.rail.RailCacheData
import org.webctc.cache.toDataClass
import org.webctc.common.types.PosInt
import org.webctc.common.types.rail.*
import org.webctc.common.types.toPosInt
import org.webctc.openapi.OpenApiRoute
import org.webctc.router.WebCTCRouter
import org.webctc.utils.requestChunk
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

/**
 * [toData] without making the server thread wait for a chunk. A point's redstone input (RailPosition#checkRSInput:
 * getBestNeighborSignal, up to 2 blocks around its root) can lie in a chunk that is not loaded or still loading
 * (Level#hasChunk is already true then); reading it would make the server thread wait for that chunk. Then the point
 * state (turning, inactive rail maps) of [previous] is kept and only the rest is read now; with no [previous] null is
 * returned (the rail is added on a later update). The chunks are requested when there is no [previous] or the switch
 * is in a block ticking chunk; a switch in a chunk that is itself only loaded (such as one requested here) does not
 * request more, so the requests do not spread along the line.
 */
fun TileEntityLargeRailCore.toDataNoWait(previous: LargeRailData?): LargeRailData? {
    if (this is TileEntityLargeRailSwitchCore) {
        val level = this.world as? ServerLevel ?: return this.toData()
        val missing = this.unloadedPointInputChunks(level)
        if (missing.isNotEmpty()) {
            if (previous == null || level.shouldTickBlocksAt(ChunkPos.asLong(this.blockPos))) {
                missing.forEach { level.requestChunk(ChunkPos.getX(it), ChunkPos.getZ(it)) }
            }
            return previous?.copy(isTrainOnRail = this.isTrainOnRail)
        }
    }
    return this.toData()
}

/** the chunks (ChunkPos longs) around the points' roots that [isTurning] / [inactiveSwitchRailMaps] read and are not loaded */
private fun TileEntityLargeRailSwitchCore.unloadedPointInputChunks(level: ServerLevel): Set<Long> {
    val missing = HashSet<Long>()
    this.switch?.points?.forEach { point ->
        if (point == null || point.forcedReversed != null) return@forEach
        val root = point.rpRoot
        for (x in intArrayOf(root.blockX - 2, root.blockX + 2)) {
            for (z in intArrayOf(root.blockZ - 2, root.blockZ + 2)) {
                if (level.chunkSource.getChunkNow(x shr 4, z shr 4) == null) missing.add(ChunkPos.asLong(x shr 4, z shr 4))
            }
        }
    }
    return missing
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
        val inactive = this.inactiveSwitchRailMaps()
        return this.allRailMaps.map { it!!.toData(it in inactive) }
    }
    return this.allRailMaps.map { it!!.toData() }
}

/**
 * The rail maps of a switch that a train cannot take now: at every point with a branch, the one of its two rail maps
 * that is not the point's active one. This is how RTM routes a train (Point#getActiveRailMap: the redstone input, or
 * the position set through RTMR's switch API). The isOpen flag of RailMapSwitch that WebCTC read before is set by
 * SwitchType#onBlockChanged against railMaps[0], while a point takes the shorter of its two rail maps as the normal
 * route; when railMaps[0] was the longer one the page showed the opposite direction, and a diamond crossing (which
 * never sets the flag) showed both lines as closed.
 */
private fun TileEntityLargeRailSwitchCore.inactiveSwitchRailMaps(): Set<RailMap> {
    val inactive = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<RailMap, Boolean>())
    this.switch?.points?.forEach { point ->
        if (point == null || point.branchDir == RailDir.NONE) return@forEach
        val active = point.getActiveRailMap(this.world)
        if (point.rmMain !== active) inactive.add(point.rmMain)
        if (point.rmBranch !== active) inactive.add(point.rmBranch)
    }
    return inactive
}

fun RailMap.toData(): IRailMapData {
    return if (this is RailMapSwitch) this.toData(false)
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

fun RailMap.toData(isNotActive: Boolean): IRailMapData {
    if (this !is RailMapSwitch) return this.toData()
    return RailMapSwitchData(
        this.startRP.toDataClass(),
        this.endRP.toDataClass(),
        this.length,
        NeighborPos(
            this.startRP.getNeighborPosData(),
            this.endRP.getNeighborPosData()
        ),
        isNotActive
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
