package org.webctc.railgroup

import net.minecraft.nbt.CompoundTag
import org.webctc.common.types.railgroup.RailGroupFolder
import kotlin.uuid.Uuid

fun RailGroupFolder.writeToNBT(): CompoundTag {
    val tag = CompoundTag()
    tag.putString("uuid", uuid.toString())
    tag.putString("name", name)
    parentUuid?.let { tag.putString("parentUuid", it.toString()) }
    return tag
}

fun RailGroupFolder.Companion.readFromNBT(tag: CompoundTag): RailGroupFolder {
    val uuid = Uuid.parse(tag.getString("uuid"))
    val name = tag.getString("name")
    val parentUuid = if (tag.contains("parentUuid")) Uuid.parse(tag.getString("parentUuid")) else null
    return RailGroupFolder(uuid, name, parentUuid)
}

fun RailGroupFolder.Companion.create(): RailGroupFolder {
    val folder = RailGroupFolder()
    RailGroupData.folderList.add(folder)
    return folder
}

fun RailGroupFolder.delete(): Boolean = RailGroupData.folderList.remove(this)
