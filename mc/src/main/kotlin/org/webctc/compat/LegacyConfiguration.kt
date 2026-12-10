package org.webctc.compat

import java.io.File

/**
 * The part of Forge 1.7.10's `net.minecraftforge.common.config.Configuration` WebCTC uses, reading and writing the same
 * file format (`config/webctc.cfg`): a 1.7.10 WebCTC config file is used as it is, and the file written here can go back
 * to a 1.7.10 server. Categories are lower case, properties are `I:` (int) or `S:` (string), names with spaces quoted,
 * categories and properties sorted by name, a `# comment` above each property (as Forge writes them).
 */
class LegacyConfiguration(private val file: File) {
    class Property(val name: String, val type: Char, var value: String, var comment: String? = null) {
        val int: Int get() = value.trim().toIntOrNull() ?: 0
        val string: String get() = value
        fun set(v: String) {
            value = v
        }

        /** 1.7.10 Property#setShowInGui: there is no config GUI here; kept for the same call sites */
        @Suppress("UNUSED_PARAMETER")
        fun setShowInGui(show: Boolean) {
        }
    }

    private val categories = sortedMapOf<String, MutableMap<String, Property>>()

    fun load() {
        categories.clear()
        if (!file.exists()) return
        var category: MutableMap<String, Property>? = null
        file.readLines(Charsets.UTF_8).forEach { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() || line.startsWith("#") -> Unit
                line.endsWith("{") && category == null -> {
                    val name = line.removeSuffix("{").trim().removeSurrounding("\"").lowercase()
                    category = categories.getOrPut(name) { sortedMapOf() }
                }

                line == "}" -> category = null
                category != null && line.length > 2 && line[1] == ':' && line.contains('=') -> {
                    val type = line[0]
                    val rest = line.substring(2)
                    val eq = if (rest.startsWith("\"")) rest.indexOf('=', rest.indexOf('"', 1)) else rest.indexOf('=')
                    if (eq > 0) {
                        val name = rest.substring(0, eq).trim().removeSurrounding("\"")
                        category!![name] = Property(name, type, rest.substring(eq + 1))
                    }
                }
            }
        }
    }

    operator fun get(category: String, key: String, default: Int): Property = get(category, key, default.toString(), 'I')

    operator fun get(category: String, key: String, default: String): Property = get(category, key, default, 'S')

    private fun get(category: String, key: String, default: String, type: Char): Property {
        val cat = categories.getOrPut(category.lowercase()) { sortedMapOf() }
        val prop = cat[key]
        if (prop != null && prop.type == type) return prop
        return Property(key, type, prop?.value?.takeIf { type != 'I' || it.trim().toIntOrNull() != null } ?: default)
            .also { cat[key] = it }
    }

    fun save() {
        file.parentFile?.mkdirs()
        val out = StringBuilder()
        out.append("# Configuration file\n\n")
        categories.forEach { (name, props) ->
            out.append(quote(name)).append(" {\n")
            var first = true
            props.values.forEach { p ->
                if (!first) out.append("\n")
                first = false
                p.comment?.lines()?.forEach { out.append("    # ").append(it).append("\n") }
                out.append("    ").append(p.type).append(':').append(quote(p.name)).append('=').append(p.value).append("\n")
            }
            out.append("}\n\n\n")
        }
        file.writeText(out.toString(), Charsets.UTF_8)
    }

    private fun quote(name: String): String =
        if (name.any { !it.isLetterOrDigit() && it != '_' && it != '-' && it != '.' }) "\"$name\"" else name
}
