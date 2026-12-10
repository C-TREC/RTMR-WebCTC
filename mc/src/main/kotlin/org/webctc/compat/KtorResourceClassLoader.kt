package org.webctc.compat

import java.io.File
import java.net.URI
import java.net.URL
import java.util.Collections
import java.util.Enumeration

/**
 * The class loader Ktor serves the frontend from (`singlePageApplication { useResources = true }`). Ktor reads resource
 * URLs of the protocols file, jar, jrt and resource only; Forge (modules) hands out `union:` URLs for the files of a mod
 * jar (`union:/<jar path>%23<n>!/<entry>`), so Ktor found no frontend there (Fabric and the 1.7.10 LaunchClassLoader
 * use jar: URLs). A union URL of an entry of a jar file is given to Ktor as the same entry's `jar:file:` URL; anything
 * else is passed on unchanged. Classes come from the parent.
 */
class KtorResourceClassLoader(parent: ClassLoader) : ClassLoader(parent) {
    override fun getResource(name: String): URL? = parent.getResource(name)?.let(::toKtorUrl)

    override fun getResources(name: String): Enumeration<URL> =
        Collections.enumeration(parent.getResources(name).toList().map(::toKtorUrl))

    companion object {
        fun toKtorUrl(url: URL): URL {
            if (url.protocol != "union") return url
            return try {
                val raw = url.toURI().rawSchemeSpecificPart // /C:/mods/WebCTC.jar%23204!/assets/webctc/html/index.html
                val sep = raw.indexOf("!/")
                val hash = raw.lastIndexOf("%23", sep)
                if (sep < 0 || hash < 0) return url
                val jar = File(URI("file://" + raw.substring(0, hash)))
                if (!jar.isFile) return url
                URL("jar:" + jar.toURI().toASCIIString() + raw.substring(sep))
            } catch (e: Exception) {
                url
            }
        }
    }
}
