package org.webctc.railgroup

import jp.ngt.rtm.electric.TileEntitySignal
import jp.ngt.rtm.entity.train.util.FormationManager
import jp.ngt.rtm.rail.TileEntityLargeRailCore
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import org.webctc.WebCTCCore
import org.webctc.cache.LoadedBlockEntities
import org.webctc.cache.rail.RailCacheData
import org.webctc.cache.readFromNBT
import org.webctc.cache.writeToNBT
import org.webctc.common.types.PosInt
import org.webctc.common.types.rail.RailMapSwitchData
import org.webctc.common.types.railgroup.*
import org.webctc.router.api.getControlCar
import org.webctc.router.api.getCurrentRailObj
import org.webctc.router.api.toData
import org.webctc.utils.LegacyBlocks
import org.webctc.utils.isKeptLoaded
import org.webctc.utils.setBlockIfChanged
import org.webctc.utils.updateBlockIfChanged
import kotlin.uuid.Uuid

fun RailGroup.isTrainOnRail(): Boolean {
    return railPosList
        .mapNotNull { RailCacheData.railMapCache[it] }
        .any { it.isTrainOnRail }
}

private fun RailGroup.isTrainOnRailDirect(): Boolean {
    if (this.isTrainOnRail()) return true
    val railPosList = this.railPosList
    val world = WebCTCCore.INSTANCE.server.overworld()
    val isTrainOnRailDirect = LoadedBlockEntities.railCores(world)
        .filter { PosInt(it.x, it.y, it.z) in railPosList }
        .any { it.isTrainOnRail }

    return isTrainOnRailDirect
}

fun RailGroup.isLocked(): Boolean {
    return RailGroupData.isLocked(this.uuid)
}

fun RailGroup.isReserved(): Boolean {
    return RailGroupData.isReserved(this.uuid)
}

fun RailGroup.getTrainName(): String {
    val rgFormation = FormationManager.getInstance().formations.values
        .find { it?.getCurrentRailObj()?.toData()?.pos in this.railPosList }

    return rgFormation?.getControlCar()?.resourceState?.name ?: "?"
}

fun RailGroup.getState(): RailGroupState {
    val isTrainOnRail = this.isTrainOnRail()
    val isReserved = this.isReserved()
    val isLocked = this.isLocked()
    val trainName = if (isTrainOnRail) this.getTrainName() else null

    return RailGroupState(this.uuid, isLocked, isReserved, isTrainOnRail, trainName)
}

fun Uuid.writeToNBT(): StringTag {
    return StringTag.valueOf(this.toString())
}

fun RailGroup.Companion.create(): RailGroup {
    val railGroup = RailGroup()
    RailGroupData.railGroupList.add(railGroup)
    return railGroup
}

fun RailGroup.delete(): Boolean {
    return RailGroupData.railGroupList.remove(this)
}

fun RailGroup.Companion.delete(uuid: Uuid): Boolean {
    return RailGroupData.railGroupList.removeAll { it.uuid == uuid }
}

fun RailGroup.writeToNBT(): CompoundTag {
    val tag = CompoundTag()
    tag.putString("name", this.name)
    tag.putString("uuid", this.uuid.toString())

    railPosList.map(PosInt::writeToNBT)
        .toNBTTagList()
        .let { tag.put("railPosTagList", it) }

    rsPosList.map(PosIntWithKey::writeToNBT)
        .toNBTTagList()
        .let { tag.put("rsPosTagList", it) }

    nextRailGroupList.map(Uuid::writeToNBT)
        .toNBTTagList()
        .let { tag.put("nextRailGroupTagList", it) }

    displayPosList.map(PosInt::writeToNBT)
        .toNBTTagList()
        .let { tag.put("displayPosTagList", it) }

    switchSettings.map(SwitchSetting::writeToNBT)
        .toNBTTagList()
        .let { tag.put("switchSettingList", it) }

    folderUuid?.let { tag.putString("folderUuid", it.toString()) }

    return tag
}

fun RailGroup.Companion.readFromNBT(nbt: CompoundTag): RailGroup {
    val uuid = Uuid.parse(nbt.getString("uuid"))
    val name = nbt.getString("name")

    val railPosList = nbt.getList("railPosTagList", Tag.TAG_COMPOUND.toInt())
        .toList()
        .map(PosInt::readFromNBT)
        .toMutableSet()

    val rsPosList = nbt.getList("rsPosTagList", Tag.TAG_COMPOUND.toInt())
        .toList()
        .map(PosIntWithKey::readFromNBT)
        .toMutableSet()

    val nextRailGroupList = nbt.getList("nextRailGroupTagList", Tag.TAG_STRING.toInt())
        .toStringList()
        .map { Uuid.parse(it) }
        .toMutableSet()

    val displayPosList = nbt.getList("displayPosTagList", Tag.TAG_COMPOUND.toInt())
        .toList()
        .map(PosInt::readFromNBT)
        .toMutableSet()

    val switchSettings = nbt.getList("switchSettingList", Tag.TAG_COMPOUND.toInt())
        .toList()
        .map(SwitchSetting::readFromNBT)
        .toMutableSet()

    val folderUuid = if (nbt.contains("folderUuid")) Uuid.parse(nbt.getString("folderUuid")) else null

    return RailGroup(
        uuid,
        name,
        railPosList,
        rsPosList,
        nextRailGroupList,
        displayPosList,
        switchSettings,
        folderUuid = folderUuid
    )
}

fun SwitchSetting.writeToNBT(): CompoundTag {
    val tag = CompoundTag()
    tag.putString("name", name)
    tag.put("settingMap", settingMap.map(SettingEntry::writeToNBT).toNBTTagList())
    tag.put("switchRsPos", switchRsPos.map(PosInt::writeToNBT).toNBTTagList())

    return tag
}

fun SwitchSetting.Companion.readFromNBT(nbt: CompoundTag): SwitchSetting {
    val name = nbt.getString("name")

    val settingMap = nbt.getList("settingMap", Tag.TAG_COMPOUND.toInt())
        .toList()
        .map(SettingEntry::readFromNBT)
        .toSet()

    val switchRsPos = nbt.getList("switchRsPos", Tag.TAG_COMPOUND.toInt())
        .toList()
        .map(PosInt::readFromNBT)
        .toSet()

    return SwitchSetting(name, switchRsPos, settingMap)
}

fun SettingEntry.writeToNBT(): CompoundTag {
    val tag = CompoundTag()
    tag.putString("key", key)
    tag.putBoolean("value", value)
    return tag
}

fun SettingEntry.Companion.readFromNBT(nbt: CompoundTag): SettingEntry {
    val key = nbt.getString("key")
    val value = nbt.getBoolean("value")
    return SettingEntry(key, value)
}

fun RailGroup.update() {
    val isTrainOnRail = this.isTrainOnRail()
    this.signalLevel = ((if (isTrainOnRail) 0
    else this.nextRailGroupList
        .mapNotNull { uuid -> RailGroupData.railGroupList.find { it.uuid == uuid } }
        .minOfOrNull { it.signalLevel } ?: 0) + 1).coerceAtMost(6)

    val world = WebCTCCore.INSTANCE.server.overworld()

    this.displayPosList
        .map { BlockPos(it.x, it.y, it.z) }
        // a signal whose chunk is still loading is set on a later update: reading it now would make the server thread
        // wait for the chunk (hasChunk is already true while it loads)
        .filter(world::isKeptLoaded)
        .map(world::getBlockEntity)
        .filterIsInstance<TileEntitySignal>()
        .filter { it.signalLevel != this.signalLevel }
        .forEach { it.setElectricity(it.x, it.y, it.z, this.signalLevel) }

    val reservedKey = RailGroupData.getReservedKey(this.uuid)
    this.switchSettings.forEach { switchSetting ->
        if (switchSetting.settingMap.any { reservedKey == it.key }) {
            switchSetting.settingMap.find { reservedKey == it.key }?.let {
                val block = if (it.value) LegacyBlocks.REDSTONE_BLOCK else LegacyBlocks.STAINED_GLASS
                switchSetting.switchRsPos.forEach {
                    world.setBlockIfChanged(it.x, it.y, it.z, block)
                }
            }
        } else if (isTrainOnRail) {
            switchSetting.switchRsPos.forEach {
                // the red variant of the block there; read once its chunk has loaded (updateBlockIfChanged)
                world.updateBlockIfChanged(BlockPos(it.x, it.y, it.z)) { current -> LegacyBlocks.of(current) }
            }
        }
    }

    val block = if (isTrainOnRail) LegacyBlocks.REDSTONE_BLOCK else LegacyBlocks.STAINED_GLASS
    this.rsPosList.forEach {
        if (it.key.isEmpty()) {
            world.setBlockIfChanged(it.x, it.y, it.z, block)
        } else {
            val isReserved = RailGroupData.isReserved(this.uuid, it.key)
            val block = if (isReserved) block else LegacyBlocks.REDSTONE_BLOCK
            world.setBlockIfChanged(it.x, it.y, it.z, block)
        }
    }
}

fun RailGroup.tick() {
    if (RailGroupData.hasReleaseFlag(this.uuid) && this.isTrainOnRailDirect()) {
        RailGroupData.unsafeRelease(this.uuid)
    }
}

fun RailGroup.hasSwitch(): Boolean {
    return this.railPosList.mapNotNull { RailCacheData.railMapCache[it] }
        .any { it.railMaps.any { it is RailMapSwitchData } }
}

// Class#getFields lists public fields only and never finds the private TileEntitySignal#signalLevel, so this is always 0
// and RailGroup#update sets the level of every display signal each time, as in the 1.7.10 version
val TileEntitySignal.signalLevel: Int
    get() = this.javaClass.fields
        .find { it.name == "signalLevel" }
        ?.apply { this.isAccessible = true }
        ?.get(this) as? Int ?: 0

fun List<Tag>.toNBTTagList(): ListTag {
    return ListTag().apply {
        this@toNBTTagList.forEach { add(it) }
    }
}

fun ListTag.toList(): List<CompoundTag> {
    return (0 until this.size).map(::getCompound)
}

fun ListTag.toStringList(): List<String> {
    return (0 until this.size).map(::getString)
}
