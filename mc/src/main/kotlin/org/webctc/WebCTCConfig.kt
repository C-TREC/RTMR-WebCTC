package org.webctc

import org.webctc.auth.SessionSecretCodec
import org.webctc.compat.LegacyConfiguration

class WebCTCConfig {
    companion object {
        var portNumber = 8080
        var accessUrl = ""
        var accessPort: Int? = 0
        lateinit var sessionEncryptKey: ByteArray
            private set
        lateinit var sessionSignKey: ByteArray
            private set

        fun preInit(cfg: LegacyConfiguration) {
            cfg.load()
            val portProperty = cfg["Network", "port number", 8080]
            portProperty.comment = "Port number used by WebCTC"
            val accessUrlProperty = cfg["Network", "access url", ""]
            accessUrlProperty.comment = "eg. http(s)://example.com. if null, display your machine GLOBAL IP address."
            val accessPortProperty = cfg["Network", "access port", 0]
            accessPortProperty.comment =
                "if 0, display webctc port number, else display this number"
            this.portNumber = portProperty.int
            // 1.7.10: "http://${if (NGTUtil.isSMP()) "localhost" else ip}" with the address from checkip.amazonaws.com,
            // evaluated in FML preInit, where isSMP() is always true (dedicated server: the server is not single player;
            // client: no world is open yet), so the default was always http://localhost. Same default here, without
            // the (unused) address lookup at start.
            this.accessUrl = accessUrlProperty.string.ifEmpty { "http://localhost" }
            this.accessPort = accessPortProperty.int.let {
                if (it == 0) portNumber
                else it
            }

            val encryptKeyProperty = cfg["Security", "session encryption key", ""]
            encryptKeyProperty.comment = "Automatically generated. Keep this value private and stable across restarts."
            encryptKeyProperty.setShowInGui(false)
            val signKeyProperty = cfg["Security", "session signing key", ""]
            signKeyProperty.comment = "Automatically generated. Keep this value private and stable across restarts."
            signKeyProperty.setShowInGui(false)
            this.sessionEncryptKey = loadOrCreateSecret(encryptKeyProperty.string) { encryptKeyProperty.set(it) }
            this.sessionSignKey = loadOrCreateSecret(signKeyProperty.string) { signKeyProperty.set(it) }
            cfg.save()
        }

        private fun loadOrCreateSecret(encoded: String, save: (String) -> Unit): ByteArray {
            SessionSecretCodec.decode(encoded)?.let { return it }

            val secret = SessionSecretCodec.generate()
            save(SessionSecretCodec.encode(secret))
            return secret
        }
    }
}
