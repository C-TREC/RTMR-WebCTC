package org.webctc.cache.auth

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.webauthn4j.authenticator.Authenticator
import com.webauthn4j.authenticator.AuthenticatorImpl
import com.webauthn4j.converter.AttestedCredentialDataConverter
import com.webauthn4j.converter.util.ObjectConverter
import com.webauthn4j.data.attestation.statement.AttestationStatement
import kotlinx.serialization.Serializable
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import org.webctc.compat.WorldSavedData
import kotlin.uuid.Uuid

class CredentialData(mapName: String) : WorldSavedData(mapName) {
    companion object {
        internal const val CURRENT_DATA_VERSION = 2
        private const val DATA_VERSION_TAG = "DataVersion"

        var credentialCache = mutableMapOf<String, MutableList<AuthenticatorEnvelope>>()

        fun registerAuthenticator(uuid: Uuid, authenticator: Authenticator) {
            val id = uuid.toString()

            credentialCache.getOrPut(id) { mutableListOf() } += AuthenticatorEnvelope(authenticator)
        }

        fun searchCredential(uuid: Uuid, credentialId: ByteArray): AuthenticatorEnvelope? {
            val id = uuid.toString()

            return credentialCache[id]?.find {
                it.authenticator.attestedCredentialData.credentialId.contentEquals(
                    credentialId
                )
            }
        }

        internal fun restoreCounter(dataVersion: Int, storedCounter: Long): Long {
            return if (dataVersion < CURRENT_DATA_VERSION) 0L else storedCounter.coerceAtLeast(0L)
        }
    }

    override fun readFromNBT(nbt: CompoundTag) {
        credentialCache.clear()
        val tagList = nbt.getList("CredentialData", Tag.TAG_COMPOUND.toInt())
        for (i in 0 until tagList.size) {
            val tag = tagList.getCompound(i)
            val id = tag.getString("uuid")
            val credentialList = tag.getList("credentials", Tag.TAG_COMPOUND.toInt())
            val authenticatorList = mutableListOf<AuthenticatorEnvelope>()
            (0 until credentialList.size)
                .map { credentialList.getCompound(it) }
                .forEach {
                    val serializedAttestedCredentialData = it.getByteArray("attestedCredentialData")
                    val serializedAttestationStatementEnvelope = it.getByteArray("attestationStatementEnvelope")
                    val signCount = restoreCounter(nbt.getInt(DATA_VERSION_TAG), it.getLong("signCount"))
                    val timeStamp = it.getLong("timeStamp")

                    val objectConverter = ObjectConverter()
                    val attestedCredentialDataConverter = AttestedCredentialDataConverter(objectConverter)
                    val attestedCredentialData =
                        attestedCredentialDataConverter.convert(serializedAttestedCredentialData)
                    val attestationStatementEnvelope = objectConverter.cborConverter.readValue(
                        serializedAttestationStatementEnvelope,
                        AttestationStatementEnvelope::class.java
                    )

                    val authenticator = AuthenticatorImpl(
                        attestedCredentialData,
                        attestationStatementEnvelope?.attestationStatement,
                        signCount
                    )

                    authenticatorList += AuthenticatorEnvelope(authenticator, timeStamp)
                }
            credentialCache[id] = authenticatorList
        }

        // Version 1 stored a synthetic login count rather than the authenticator's
        // actual counter.  Those values are unsafe to reuse and must be reset once.
        if (nbt.getInt(DATA_VERSION_TAG) < CURRENT_DATA_VERSION) markDirty()
    }

    override fun writeToNBT(nbt: CompoundTag) {
        nbt.putInt(DATA_VERSION_TAG, CURRENT_DATA_VERSION)
        val tagList = ListTag()
        credentialCache.forEach {
            val tag = CompoundTag()
            tag.putString("uuid", it.key)
            val credentialList = ListTag()
            it.value.forEach {
                val credential = CompoundTag()
                val objectConverter = ObjectConverter()

                credential.putByteArray(
                    "attestedCredentialData",
                    AttestedCredentialDataConverter(objectConverter).convert(it.authenticator.attestedCredentialData)
                )

                credential.putByteArray(
                    "attestationStatementEnvelope",
                    objectConverter.cborConverter.writeValueAsBytes(
                        AttestationStatementEnvelope(it.authenticator.attestationStatement)
                    )
                )
                credential.putLong("signCount", it.authenticator.counter)

                credential.putLong("timeStamp", it.timeStamp)

                credentialList.add(credential)
            }
            tag.put("credentials", credentialList)
            tagList.add(tag)
        }
        nbt.put("CredentialData", tagList)
    }

}


data class AuthenticatorEnvelope(
    val authenticator: Authenticator,
    val timeStamp: Long = System.currentTimeMillis()
) {
    val signCount: Long
        get() = authenticator.counter

    fun updateSignCount(reportedCounter: Long) {
        authenticator.counter = reportedCounter.coerceAtLeast(0L)
    }
}

@Serializable
internal class AttestationStatementEnvelope @JsonCreator constructor(
    @field:JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXTERNAL_PROPERTY,
        property = "fmt"
    ) @field:JsonProperty("attStmt") @param:JsonProperty(
        "attStmt"
    ) val attestationStatement: AttestationStatement?
) {
    @get:JsonProperty("fmt")
    val format: String?
        get() = attestationStatement?.format
}
