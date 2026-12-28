package org.webctc.cache.signal

import jp.ngt.rtm.electric.BlockSignal
import jp.ngt.rtm.electric.TileEntitySignal
import net.minecraft.core.BlockPos
import org.webctc.WebCTCCore
import org.webctc.cache.LoadedBlockEntities
import org.webctc.cache.PosCacheData
import org.webctc.common.types.PosInt
import org.webctc.common.types.signal.SignalData
import org.webctc.router.api.toDataClass

class SignalCacheData(mapName: String) : PosCacheData<SignalData>(mapName, SignalData::class) {
    companion object {
        var signalMapCache = mutableMapOf<PosInt, SignalData>()
    }

    override fun getMapCache(): MutableMap<PosInt, SignalData> {
        return signalMapCache
    }

    override val TAG_NAME: String
        get() = "SignalCache"

    fun update() {
        val world = WebCTCCore.INSTANCE.server.overworld()
        try {
            val coreList = signalMapCache
                .filter {
                    // a cached signal stays until its chunk is loaded; then it stays only if the signal is still there.
                    // getChunkNow, not hasChunk: hasChunk is already true while the chunk is still loading, and reading
                    // the block then made the server thread wait until the chunk had loaded (1.7.10 chunkExists = loaded)
                    val chunk = world.chunkSource.getChunkNow(blockToChunk(it.key.x), blockToChunk(it.key.z))
                    chunk == null || chunk.getBlockState(BlockPos(it.key.x, it.key.y, it.key.z)).block is BlockSignal
                }.toMutableMap().apply {
                    LoadedBlockEntities.signals(world)
                        .associate { PosInt(it.x, it.y, it.z) to it.toDataClass() }
                        .let { this.putAll(it) }
                }
            signalMapCache = coreList
            this.markDirty()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun blockToChunk(blockCoordinate: Int): Int = Math.floorDiv(blockCoordinate, 16)
}
