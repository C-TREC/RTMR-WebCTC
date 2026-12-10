package org.webctc.cache

import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.serializer
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import org.webctc.compat.WorldSavedData
import org.webctc.common.types.kotlinxJson
import org.webctc.railgroup.toList
import org.webctc.railgroup.toNBTTagList
import kotlin.reflect.KClass

abstract class CacheData<T : Any>(mapName: String, private val clazz: KClass<T>) : WorldSavedData(mapName) {
    abstract fun getMapCache(): MutableMap<String, T>

    abstract val TAG_NAME: String

    @OptIn(InternalSerializationApi::class)
    private fun fromJson(json: String): T {
        return kotlinxJson.decodeFromString(clazz.serializer(), json)
    }

    @OptIn(InternalSerializationApi::class)
    private fun toJson(json: T): String {
        return kotlinxJson.encodeToString(clazz.serializer(), json)
    }

    override fun readFromNBT(nbt: CompoundTag) {
        getMapCache().clear()
        nbt.getList(TAG_NAME, Tag.TAG_COMPOUND.toInt()).toList().forEach { tag ->
            val key = tag.getString("pos")
            val json = tag.getString("json")
            val value = fromJson(json)
            getMapCache()[key] = value
        }
    }

    override fun writeToNBT(nbt: CompoundTag) {
        val tagList = getMapCache().map {
            CompoundTag().apply {
                putString("pos", it.key)
                putString("json", toJson(it.value))
            }
        }.toNBTTagList()
        nbt.put(TAG_NAME, tagList)
    }
}