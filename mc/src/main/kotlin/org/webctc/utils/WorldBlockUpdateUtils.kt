package org.webctc.utils

import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState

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
): Boolean {
    val pos = BlockPos(x, y, z)
    if (getBlockState(pos) === state) {
        return false
    }
    return setBlock(pos, state, flags)
}
