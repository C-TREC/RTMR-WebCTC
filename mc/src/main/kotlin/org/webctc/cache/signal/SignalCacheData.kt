package org.webctc.cache.signal

import jp.ngt.rtm.electric.BlockSignal
import jp.ngt.rtm.electric.TileEntitySignal
import net.minecraft.core.BlockPos
import org.webctc.WebCTCCore
import tw.com.c_trec.rtmr.compat.script.LegacyMappingsReborn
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
                    !world.chunkSource.hasChunk(blockToChunk(it.key.x), blockToChunk(it.key.z))
                            || world.getBlockState(BlockPos(it.key.x, it.key.y, it.key.z)).block is BlockSignal
                }.toMutableMap().apply {
                    LegacyMappingsReborn.loadedBlockEntities(world)
                        .filterIsInstance<TileEntitySignal>()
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
