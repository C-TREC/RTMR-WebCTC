package org.webctc.auth

import java.security.SecureRandom
import java.util.Base64

internal object SessionSecretCodec {
    private const val SECRET_LENGTH = 16

    fun decode(encoded: String): ByteArray? {
        if (encoded.isBlank()) return null
        return runCatching { Base64.getDecoder().decode(encoded) }
            .getOrNull()
            ?.takeIf { it.size == SECRET_LENGTH }
    }

    fun encode(secret: ByteArray): String = Base64.getEncoder().encodeToString(secret)

    fun generate(): ByteArray {
        return ByteArray(SECRET_LENGTH).also { SecureRandom().nextBytes(it) }
    }
}
