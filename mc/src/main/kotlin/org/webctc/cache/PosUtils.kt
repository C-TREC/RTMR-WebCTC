package org.webctc.cache

import jp.ngt.rtm.rail.util.RailPosition
import net.minecraft.nbt.CompoundTag
import org.webctc.common.types.PosInt
import org.webctc.common.types.rail.WebCTCRailPosition
import org.webctc.common.types.railgroup.PosIntWithKey

fun PosInt.Companion.readFromNBT(tag: CompoundTag): PosInt {
    val x = tag.getInt("x")
    val y = tag.getInt("y")
    val z = tag.getInt("z")
    return PosInt(x, y, z)
}

fun PosInt.writeToNBT(): CompoundTag {
    val tag = CompoundTag()
    tag.putInt("x", this.x)
    tag.putInt("y", this.y)
    tag.putInt("z", this.z)
    return tag
}

fun RailPosition.toDataClass(): WebCTCRailPosition {
    return WebCTCRailPosition(
        this.blockX,
        this.blockY,
        this.blockZ,
        this.switchType,
        this.direction,
        this.height,
        this.posX,
        this.posY,
        this.posZ
    )
}

fun PosIntWithKey.Companion.readFromNBT(tag: CompoundTag): PosIntWithKey {
    val key = if (tag.contains("key")) tag.getString("key") else ""
    val x = tag.getInt("x")
    val y = tag.getInt("y")
    val z = tag.getInt("z")
    return PosIntWithKey(x, y, z, key)
}

fun PosIntWithKey.writeToNBT(): CompoundTag {
    val tag = CompoundTag()
    tag.putInt("x", this.x)
    tag.putInt("y", this.y)
    tag.putInt("z", this.z)
    this.key.takeIf { it.isNotEmpty() }?.let { tag.putString("key", it) }
    return tag
}