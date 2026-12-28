package org.webctc.cache

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.entity.BlockEntity
import jp.ngt.rtm.electric.TileEntitySignal
import jp.ngt.rtm.rail.TileEntityLargeRailCore
import tw.com.c_trec.rtmr.api.rail.LoadedRailBlocks
import tw.com.c_trec.rtmr.mixin.ChunkMapChunksInvoker

/**
 * The block entities of one type in the loaded chunks of a server level: what
 * `LegacyMappingsReborn.loadedBlockEntities(world).filterIsInstance<T>()` gives (the same chunks in the same order,
 * 1.7.10 World#loadedTileEntityList), without first copying every block entity of the loaded chunks into a list.
 * The rail and signal caches refresh every 10 ticks; with a large view distance that copy would be most of their time.
 */
object LoadedBlockEntities {
    /** RealTrainMod:Reborn's index of the loaded rail cores and signals */
    private val railIndex: Boolean = try {
        Class.forName("tw.com.c_trec.rtmr.api.rail.LoadedRailBlocks")
        true
    } catch (e: Throwable) {
        false
    }

    /**
     * The rail cores of the loaded chunks: RTMR's index when it has one (the same rail cores, without walking the tens
     * of thousands of rail base blocks of the loaded chunks), else the walk.
     */
    fun railCores(world: ServerLevel): List<TileEntityLargeRailCore> =
        if (railIndex) LoadedRailBlocks.railCores(world) else of<TileEntityLargeRailCore>(world)

    /** The signals of the loaded chunks, as [railCores]. */
    fun signals(world: ServerLevel): List<TileEntitySignal> =
        if (railIndex) LoadedRailBlocks.signals(world) else of<TileEntitySignal>(world)

    inline fun <reified T : BlockEntity> of(world: ServerLevel): List<T> {
        val out = ArrayList<T>()
        for (holder in (world.chunkSource.chunkMap as ChunkMapChunksInvoker).`rtmr$getChunks`()) {
            val chunk = holder.fullChunk ?: continue
            for (blockEntity in chunk.blockEntities.values) {
                if (blockEntity is T) out.add(blockEntity)
            }
        }
        return out
    }
}
