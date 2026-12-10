package org.webctc.compat

import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.saveddata.SavedData

/**
 * 1.7.10 WorldSavedData on 1.20.1 SavedData: same names and the same NBT layout, so the files of the 1.7.10 version
 * (`<world>/data/<name>.dat`, gzip NBT with the "data" compound) load unchanged.
 */
abstract class WorldSavedData(val mapName: String) : SavedData() {
    abstract fun readFromNBT(nbt: CompoundTag)

    abstract fun writeToNBT(nbt: CompoundTag)

    override fun save(tag: CompoundTag): CompoundTag {
        writeToNBT(tag)
        return tag
    }

    fun markDirty() = setDirty()
}

/** 1.7.10 MapStorage#loadData + setData: the stored data, or a new (empty) one registered under [name] */
fun <T : WorldSavedData> ServerLevel.loadOrCreateData(name: String, factory: (String) -> T): T {
    return dataStorage.computeIfAbsent({ tag -> factory(name).also { it.readFromNBT(tag) } }, { factory(name) }, name)
}
