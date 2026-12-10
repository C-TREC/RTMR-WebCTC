package org.webctc.cache

import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.serializer
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import org.webctc.compat.WorldSavedData
import org.webctc.common.types.PosInt
import org.webctc.common.types.kotlinxJson
import org.webctc.railgroup.toList
import org.webctc.railgroup.toNBTTagList
import kotlin.reflect.KClass

@OptIn(InternalSerializationApi::class)
abstract class PosCacheData<T : Any>(mapName: String, private val clazz: KClass<T>) : WorldSavedData(mapName) {
    abstract fun getMapCache(): MutableMap<PosInt, T>

    abstract val TAG_NAME: String

    private fun fromJson(json: String): T {
        return kotlinxJson.decodeFromString(clazz.serializer(), json)
    }

    private fun toJson(json: T): String {
        return kotlinxJson.encodeToString(clazz.serializer(), json)
    }

    override fun readFromNBT(nbt: CompoundTag) {
        getMapCache().clear()
        nbt.getList(TAG_NAME, Tag.TAG_COMPOUND.toInt()).toList().forEach { tag ->
            val pos = PosInt.readFromNBT(tag.getCompound("pos"))
            val json = tag.getString("json")
            val value = this.fromJson(json)
            getMapCache()[pos] = value
        }
    }

    override fun writeToNBT(nbt: CompoundTag) {
        val tagList = getMapCache().map {
            CompoundTag().apply {
                put("pos", it.key.writeToNBT())
                putString("json", toJson(it.value))
            }
        }.toNBTTagList()
        nbt.put(TAG_NAME, tagList)
    }
}