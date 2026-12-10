package org.webctc.cache.tecon

import kotlinx.serialization.PolymorphicSerializer
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import org.webctc.compat.WorldSavedData
import org.webctc.common.types.kotlinxJson
import org.webctc.common.types.tecon.TeCon
import org.webctc.common.types.tecon.shape.IShape
import org.webctc.railgroup.toList
import org.webctc.railgroup.toNBTTagList
import org.webctc.railgroup.toStringList
import kotlin.uuid.Uuid

class TeConData(mapName: String) : WorldSavedData(mapName) {
    companion object {
        var teConList = mutableMapOf<Uuid, TeCon>()

        fun create(): TeCon {
            val teCon = TeCon()
            teConList[teCon.uuid] = teCon
            return teCon
        }
    }

    override fun readFromNBT(nbt: CompoundTag) {
        teConList = nbt.getList("teConList", Tag.TAG_COMPOUND.toInt())
            .toList()
            .associate {
                val uuid = Uuid.parse(it.getString("uuid"))
                val teCon = if (it.contains("json")) {
                    kotlinxJson.decodeFromString(TeCon.serializer(), it.getString("json"))
                } else {
                    TeCon.readFromNBT(it.getCompound("data"))
                }
                uuid to teCon
            }.toMutableMap()
    }

    override fun writeToNBT(nbt: CompoundTag) {
        teConList
            .map {
                CompoundTag().apply {
                    putString("uuid", it.key.toString())
                    put("data", it.value.writeToNBT())
                }
            }.toNBTTagList()
            .let { nbt.put("teConList", it) }
    }
}

fun TeCon.delete(): Boolean {
    return TeConData.teConList.remove(this.uuid) != null
}

private fun TeCon.writeToNBT(): CompoundTag {
    val nbt = CompoundTag()
    nbt.putString("uuid", this.uuid.toString())
    nbt.putString("name", this.name)
    this.parts.map {
        kotlinxJson.encodeToString(PolymorphicSerializer(IShape::class), it)
    }.map(StringTag::valueOf).toNBTTagList().let {
        nbt.put("parts", it)
    }
    return nbt
}

private fun TeCon.Companion.readFromNBT(nbt: CompoundTag): TeCon {
    val uuid = Uuid.parse(nbt.getString("uuid"))
    val name = nbt.getString("name")
    val parts = nbt.getList("parts", Tag.TAG_STRING.toInt())
        .toStringList()
        .map { kotlinxJson.decodeFromString(PolymorphicSerializer(IShape::class), it) }
    return TeCon(uuid, name, parts)
}