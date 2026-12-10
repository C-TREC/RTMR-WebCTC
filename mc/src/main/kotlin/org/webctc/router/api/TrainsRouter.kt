package org.webctc.router.api

import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import jp.ngt.rtm.entity.train.EntityTrainBase
import jp.ngt.rtm.entity.train.parts.EntityFloor
import jp.ngt.rtm.entity.train.util.TrainState.TrainStateType
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase
import org.webctc.cache.RuntimeSnapshotData
import org.webctc.common.types.PosDouble
import org.webctc.common.types.trains.CustomButtonData
import org.webctc.common.types.trains.TrainData
import org.webctc.openapi.OpenApiRoute
import org.webctc.router.WebCTCRouter

class TrainsRouter : WebCTCRouter() {

    override fun install(application: Route): Route.() -> Unit = {
        @OpenApiRoute(summary = "List trains", response = TrainData::class, responseList = true)
        get {
            call.respond(RuntimeSnapshotData.trains())
        }
        @OpenApiRoute(summary = "Get a train", response = TrainData::class)
        get("/{EntityId}") {
            val eId = call.parameters["EntityId"]?.toInt()
            val train = eId?.let(RuntimeSnapshotData::train)

            if (train == null) {
                call.respond(HttpStatusCode.NotFound)
            } else {
                call.respond(train)
            }
        }
    }
}

fun EntityTrainBase.toData(): TrainData {
    return TrainData(
        this.formation?.id,
        this.id,
        this.speed,
        this.notch,
        this.modelName,
        this.isControlCar,
        this.signal,
        // 1.7.10 riddenByEntity (one rider) = the first passenger
        this.firstPassenger?.name?.string ?: "",
        EntityVehicleBase::class.java.getDeclaredField("vehicleFloors")
            .apply { isAccessible = true }.get(this)
            ?.let { vehicleFloors ->
                (vehicleFloors as List<*>)
                    .filterIsInstance<EntityFloor>()
                    .map { entityFloor -> entityFloor.firstPassenger?.name?.string }
            } ?: listOf(),
        PosDouble(this.x, this.y, this.z),
        this.trainStateBytes(),
        this.resourceState.name,
        this.resourceState.resourceSet.config.customButtons.mapIndexed { i, list ->
            val value = this.resourceState.dataMap.getInt("Button$i")
            val text = if (list.size > value) list[value] else null
            CustomButtonData(value, text)
        },
        this.resourceState.dataMap.entries.map { (key, value) -> key to value.toString() }.toMap()
    )
}

private val trainStateTypesById: Map<Int, TrainStateType> by lazy {
    TrainStateType.values().associateBy { it.id }
}

/**
 * KaizPatchX EntityTrainBase#getByteArray: the train states by id (0..15, at least 16 bytes). RTMR keeps them in the
 * resource state's data map; getTrainStateData(id) is the KaizPatchX accessor (ids without a state stay 0).
 */
private fun EntityTrainBase.trainStateBytes(): ByteArray {
    return ByteArray(16) { i -> if (trainStateTypesById.containsKey(i)) this.getTrainStateData(i) else 0 }
}
