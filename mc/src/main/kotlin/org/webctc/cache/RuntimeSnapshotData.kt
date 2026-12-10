package org.webctc.cache

import jp.ngt.rtm.entity.train.EntityTrainBase
import jp.ngt.rtm.entity.train.util.FormationManager
import org.webctc.WebCTCCore
import org.webctc.common.types.trains.FormationData
import org.webctc.common.types.trains.TrainData
import org.webctc.router.api.toData

/**
 * Immutable runtime data published by the Minecraft server thread.
 *
 * Ktor handlers run on Netty event-loop threads and must never traverse the
 * live world, entity lists, formations, or tile entities.  The server tick
 * builds a complete snapshot and publishes it with one volatile write; HTTP
 * handlers only serialize the already detached DTOs below.
 */
object RuntimeSnapshotData {
    private data class Snapshot(
        val formations: List<FormationData>,
        val formationsById: Map<Long, FormationData>,
        val trains: List<TrainData>,
        val trainsById: Map<Int, TrainData>,
        val trainsByFormation: Map<Long, List<TrainData>>
    ) {
        companion object {
            val EMPTY = Snapshot(emptyList(), emptyMap(), emptyList(), emptyMap(), emptyMap())
        }
    }

    @Volatile
    private var snapshot = Snapshot.EMPTY

    private val warnedTrainIds = mutableSetOf<Int>()
    private val warnedFormationIds = mutableSetOf<Long>()
    private var runtimeFailureLogged = false

    fun update() {
        try {
            updateSnapshot()
            runtimeFailureLogged = false
        } catch (e: Exception) {
            // RTM can expose partially initialized formation data while a world is
            // starting or a formation is being rebuilt.  A failed refresh must not
            // stop the Minecraft server; keep serving the last complete snapshot.
            if (!runtimeFailureLogged) {
                warn("runtime data", e)
                runtimeFailureLogged = true
            }
        }
    }

    private fun updateSnapshot() {
        val world = WebCTCCore.INSTANCE.server.overworld()
        val trains = world.allEntities
            .toList()
            .filterIsInstance<EntityTrainBase>()
            .mapNotNull { train ->
                try {
                    train.toData().also { warnedTrainIds.remove(train.id) }
                } catch (e: Exception) {
                    if (warnedTrainIds.add(train.id)) {
                        warn("train entity ${train.id}", e)
                    }
                    null
                }
            }
        val trainsById = trains.associateBy { it.id }

        val formationManager: FormationManager? = FormationManager.getInstance()
        val formationObjects = formationManager?.formations?.values
            ?.filterNotNull()
            ?.toList()
            ?: emptyList()
        val formations = formationObjects.mapNotNull { formation ->
            try {
                formation.toData(trainsById).also { warnedFormationIds.remove(formation.id) }
            } catch (e: Exception) {
                if (warnedFormationIds.add(formation.id)) {
                    warn("formation ${formation.id}", e)
                }
                null
            }
        }
        val trainsByFormation = formationObjects.associate { formation ->
            formation.id to (formation.entries?.filterNotNull()?.mapNotNull { entry ->
                entry.train?.id?.let(trainsById::get)
            } ?: emptyList())
        }

        snapshot = Snapshot(
            formations = formations,
            formationsById = formations.associateBy { it.id },
            trains = trains,
            trainsById = trainsById,
            trainsByFormation = trainsByFormation
        )
    }

    fun clear() {
        snapshot = Snapshot.EMPTY
        warnedTrainIds.clear()
        warnedFormationIds.clear()
        runtimeFailureLogged = false
    }

    fun formations(): List<FormationData> = snapshot.formations

    fun formation(id: Long): FormationData? = snapshot.formationsById[id]

    fun trains(): List<TrainData> = snapshot.trains

    fun train(id: Int): TrainData? = snapshot.trainsById[id]

    fun formationTrains(id: Long): List<TrainData>? =
        if (snapshot.formationsById.containsKey(id)) snapshot.trainsByFormation[id] ?: emptyList()
        else null

    private fun warn(subject: String, error: Exception) {
        val reason = error.message ?: error.javaClass.name
        WebCTCCore.LOGGER.warn("[WebCTC] Skipping runtime snapshot for $subject: $reason")
    }
}
