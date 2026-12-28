package org.webctc.utils

import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.TicketType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import java.util.WeakHashMap

/**
 * The 1.7.10 (block, metadata) pairs WebCTC writes, as 1.20.1 block states. WebCTC always wrote metadata 14
 * (setBlock(x, y, z, block, 14, 3)); for the colored blocks 14 is red.
 */
object LegacyBlocks {
    /** Blocks.redstone_block, metadata 14 (no variants) */
    val REDSTONE_BLOCK: BlockState get() = Blocks.REDSTONE_BLOCK.defaultBlockState()

    /** Blocks.stained_glass, metadata 14 = red stained glass */
    val STAINED_GLASS: BlockState get() = Blocks.RED_STAINED_GLASS.defaultBlockState()

    private val COLORED = listOf("stained_glass_pane", "stained_glass", "wool", "carpet", "terracotta")

    /**
     * 1.7.10 setBlock(x, y, z, getBlock(x, y, z), 14): the block already there with metadata 14. Colored blocks (stained
     * glass / pane, wool, carpet, stained clay) become their red variant; other blocks have no metadata variant in
     * 1.20.1 and stay as they are.
     */
    fun of(current: BlockState): BlockState {
        val id = BuiltInRegistries.BLOCK.getKey(current.block)
        if (id.namespace == "minecraft" && !id.path.contains("glazed")) {
            val kind = COLORED.find { id.path.endsWith("_$it") && id.path != it }
            if (kind != null && id.path != "red_$kind") {
                val red = BuiltInRegistries.BLOCK.get(ResourceLocation("minecraft", "red_$kind"))
                if (red != Blocks.AIR) return red.defaultBlockState()
            }
        }
        return current
    }
}

private val KEEP_LOADED: TicketType<ChunkPos> =
    TicketType.create("webctc_railgroup", Comparator.comparingLong(ChunkPos::toLong))
private val keptChunks = WeakHashMap<ServerLevel, MutableSet<Long>>()
/** the chunks that have a KEEP_LOADED ticket (the kept chunks and their neighbours) */
private val ticketed = WeakHashMap<ServerLevel, MutableSet<Long>>()

/**
 * Keeps the chunk of a position WebCTC reads or writes every tick loaded from the first access on, as 1.7.10 did:
 * there a chunk a mod read stayed loaded, here a chunk read without a ticket is unloaded again right away and read
 * from disk on the server thread again in the next tick. The chunk and its 8 neighbours are kept fully loaded (a
 * radius 0 ticket each), so the redstone the output drives (block updates, immediate) reaches the next chunks too.
 * None of them is made ticking: with a radius 1 ticket the block entities of the middle chunk (RTM lights, crossing
 * gates, signal controllers ...) would tick with no player near and read the blocks around them every tick, which
 * would keep the chunks next to it loaded as well. Scheduled ticks (repeaters, comparators)
 * need entity ticking chunks and did not run there either way.
 */
fun Level.keepLoaded(pos: BlockPos) {
    if (this !is ServerLevel) return
    val centre = ChunkPos(pos)
    val kept = keptChunks.getOrPut(this) { HashSet() }
    if (!kept.add(centre.toLong())) return
    for (dx in -1..1) {
        for (dz in -1..1) {
            val chunk = ChunkPos(centre.x + dx, centre.z + dz)
            if (ticketed.getOrPut(this) { HashSet() }.add(chunk.toLong())) {
                chunkSource.addRegionTicket(KEEP_LOADED, chunk, 0, chunk)
            }
        }
    }
}

/** kept centre chunks whose 3x3 chunks have all loaded (kept chunks are never let go, so they stay loaded) */
private val loadedKept = WeakHashMap<ServerLevel, MutableSet<Long>>()

/**
 * [keepLoaded], and whether those chunks have loaded yet. Level#hasChunk is already true while a chunk with a ticket
 * is still loading, and a read or write there makes the server thread wait until it has loaded, so a position whose
 * chunks are still loading is read or written on a later tick. Only false for a while after the first access.
 */
fun Level.isKeptLoaded(pos: BlockPos): Boolean {
    if (this !is ServerLevel) return true
    keepLoaded(pos)
    val centre = ChunkPos(pos)
    val loaded = loadedKept.getOrPut(this) { HashSet() }
    if (centre.toLong() in loaded) return true
    for (dx in -1..1) {
        for (dz in -1..1) {
            if (chunkSource.getChunkNow(centre.x + dx, centre.z + dz) == null) return false
        }
    }
    loaded.add(centre.toLong())
    return true
}

private class PendingWrite(val flags: Int, val compute: (BlockState) -> BlockState)

/** writes waiting for their chunks to load, in the order they were made */
private val pendingWrites = WeakHashMap<ServerLevel, LinkedHashMap<BlockPos, PendingWrite>>()

/**
 * Avoids Minecraft/ProjectRed neighbour-update cascades when WebCTC is asking
 * for the block state that is already present.
 */
fun Level.setBlockIfChanged(
    x: Int,
    y: Int,
    z: Int,
    state: BlockState,
    flags: Int = 3,
): Boolean = updateBlockIfChanged(BlockPos(x, y, z), flags, replaces = true) { state }

/**
 * Sets the block at [pos] to compute(the block there) unless that is the block already there. While the chunks of
 * [pos] are still loading ([isKeptLoaded]) the write is kept and done on the first tick they have loaded
 * ([flushPendingBlockWrites]) instead of making the server thread wait for them; a later write to the same position
 * replaces it ([replaces]) or is done after it.
 */
fun Level.updateBlockIfChanged(
    pos: BlockPos,
    flags: Int = 3,
    replaces: Boolean = false,
    compute: (BlockState) -> BlockState,
): Boolean {
    if (this !is ServerLevel) return applyIfChanged(pos, flags, compute)
    val pending = pendingWrites[this]
    if (!isKeptLoaded(pos)) {
        val map = pending ?: LinkedHashMap<BlockPos, PendingWrite>().also { pendingWrites[this] = it }
        val before = map.remove(pos)
        map[pos] = if (replaces || before == null) PendingWrite(flags, compute)
        else PendingWrite(flags) { compute(before.compute(it)) }
        return false
    }
    val before = pending?.remove(pos)
    if (before != null && !replaces) applyIfChanged(pos, before.flags, before.compute)
    return applyIfChanged(pos, flags, compute)
}

private fun Level.applyIfChanged(pos: BlockPos, flags: Int, compute: (BlockState) -> BlockState): Boolean {
    val current = getBlockState(pos)
    val state = compute(current)
    if (current === state) {
        return false
    }
    return setBlock(pos, state, flags)
}

/** Does the writes [updateBlockIfChanged] kept whose chunks have loaded since. Called every server tick. */
fun flushPendingBlockWrites() {
    if (pendingWrites.isEmpty()) return
    for (level in pendingWrites.keys.toList()) {
        val map = pendingWrites[level] ?: continue
        for (pos in map.keys.toList()) {
            if (!level.isKeptLoaded(pos)) continue
            val write = map.remove(pos) ?: continue
            level.applyIfChanged(pos, write.flags, write.compute)
        }
        if (map.isEmpty()) pendingWrites.remove(level)
    }
}

/** lasts 40 ticks after the last request: the caches read the chunk on one of their next updates (every 10 ticks) */
private val READ_LATER: TicketType<ChunkPos> =
    TicketType.create("webctc_read", Comparator.comparingLong(ChunkPos::toLong), 40)

/**
 * Asks for a chunk to be loaded (loaded, not ticking: the level a read loads it at) without waiting for it; the caller
 * reads it on a later update, once getChunkNow has it.
 */
fun ServerLevel.requestChunk(chunkX: Int, chunkZ: Int) {
    val pos = ChunkPos(chunkX, chunkZ)
    chunkSource.addRegionTicket(READ_LATER, pos, 0, pos)
}
