package org.webctc.cache.rail

import io.ktor.server.websocket.*
import jp.ngt.rtm.rail.TileEntityLargeRailCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import tw.com.c_trec.rtmr.compat.script.LegacyMappingsReborn
import org.webctc.WebCTCCore
import org.webctc.cache.PosCacheData
import org.webctc.common.types.PosInt
import org.webctc.common.types.rail.LargeRailData
import org.webctc.router.api.RailRouter
import org.webctc.router.api.toData

class RailCacheData(mapName: String) : PosCacheData<LargeRailData>(mapName, LargeRailData::class) {
    companion object {
        var railMapCache = mutableMapOf<PosInt, LargeRailData>()

        @Volatile
        var railMapSnapshot: Map<PosInt, LargeRailData> = emptyMap()
            private set

        fun publishSnapshot() {
            railMapSnapshot = railMapCache.toMap()
        }

        /**
         * Invalid rail cores are reported once while they remain invalid.  WebCTC
         * refreshes this cache several times per second, so logging every failed
         * conversion would otherwise flood the server console.
         */
        private val warnedInvalidRails = mutableSetOf<PosInt>()
    }

    override fun getMapCache(): MutableMap<PosInt, LargeRailData> {
        return railMapCache
    }

    override val TAG_NAME: String
        get() = "RailCache"

    fun update() {
        val world = WebCTCCore.INSTANCE.server.overworld()
        try {
            val coreList = railMapCache
                // getChunkFromBlockCoords loads the chunk as a side effect.  Rail cache
                // refreshes must only inspect the provider when deciding which cached
                // entries belong to currently unloaded chunks.
                // (1.20.1: ChunkSource#hasChunk = 1.7.10 chunkExists, ServerLevel#getChunk = loadChunk)
                .filter { !world.chunkSource.hasChunk(blockToChunk(it.key.x), blockToChunk(it.key.z)) }
                .toMutableMap().also {
                    it
                        .filter { it.value.isTrainOnRail }
                        .filter { !world.chunkSource.hasChunk(blockToChunk(it.key.x), blockToChunk(it.key.z)) }
                        .forEach { (key) ->
                            world.getChunk(blockToChunk(key.x), blockToChunk(key.z))
                        }
                }.apply {
                    // 1.7.10 World#loadedTileEntityList: RTMR's equivalent (block entities of the loaded chunks)
                    LegacyMappingsReborn.loadedBlockEntities(world)
                        .filterIsInstance<TileEntityLargeRailCore>()
                        .forEach { railCore ->
                            val position = PosInt(railCore.x, railCore.y, railCore.z)
                            try {
                                this[position] = railCore.toData()
                                warnedInvalidRails.remove(position)
                            } catch (e: Exception) {
                                if (warnedInvalidRails.add(position)) {
                                    val reason = e.message ?: e.javaClass.name
                                    WebCTCCore.LOGGER.warn(
                                        "[WebCTC] Skipping invalid RTM rail core at " +
                                                "dim=0, " +
                                                "x=${position.x}, y=${position.y}, z=${position.z}: $reason"
                                    )
                                }
                            }
                        }
                }

            val diff = coreList.filter { railMapCache[it.key] != it.value }
            if (diff.isNotEmpty()) {
                RailRouter.connections.forEach {
                    MainScope().launch(Dispatchers.IO) {
                        try {
                            it.session.sendSerialized(diff.values)
                        } catch (e: Exception) {
                            WebCTCCore.LOGGER.warn(e.message)
                        }
                    }
                }
                this.markDirty()
            } else if (railMapCache.any { !coreList.contains(it.key) }) {
                this.markDirty()
            }
            railMapCache = coreList
            publishSnapshot()
        } catch (e: Exception) {
            WebCTCCore.LOGGER.warn(e.message)
        }
    }

    private fun blockToChunk(blockCoordinate: Int): Int = Math.floorDiv(blockCoordinate, 16)
}
