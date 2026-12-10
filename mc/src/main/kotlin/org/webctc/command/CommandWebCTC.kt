package org.webctc.command

import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Player
import org.webctc.WebCTCConfig
import org.webctc.WebCTCCore
import org.webctc.cache.waypoint.WayPointCacheData
import org.webctc.common.types.PosDouble
import org.webctc.common.types.waypoint.WayPoint
import org.webctc.router.PlayerSessionManager

object CommandWebCTC : LegacyCommand() {

    override val name = "webctc"

    fun getCommandUsage() = "/webctc waypoint create <identifier> <displayName>"

    override fun processCommand(source: CommandSourceStack, args: Array<String>) {
        val sender = source.entity
        if (sender is Player) {
            if (args.isNotEmpty()) {
                when (args[0]) {
                    "waypoint" -> {
                        if (args.size >= 2) {
                            if (args[1] == "create" && args.size >= 4) {
                                val pos = PosDouble(sender.x, sender.y, sender.z)
                                val waypoint = WayPoint(args[2], args.drop(3).joinToString(" "), pos)
                                WayPointCacheData.wayPointCache[args[2]] = waypoint
                                WebCTCCore.INSTANCE.wayPointData.markDirty()
                                source.sendSystemMessage(Component.literal("Waypoint created."))
                            } else if (args[1] == "delete" && args.size >= 3) {
                                val waypoint = WayPointCacheData.wayPointCache.remove(args[2])
                                if (waypoint != null) {
                                    WebCTCCore.INSTANCE.wayPointData.markDirty()
                                    source.sendSystemMessage(Component.literal("Waypoint deleted."))
                                } else {
                                    source.sendSystemMessage(Component.literal("Waypoint not found."))
                                }
                            }
                        }
                    }

                    "auth" -> {
                        val sessionKey = PlayerSessionManager.createSession(sender)
                        source.sendSystemMessage(urlMessage("/auth/mc-session-login?key=$sessionKey"))
                    }

                    "swagger" -> {
                        source.sendSystemMessage(urlMessage("/swagger"))
                    }
                }
            }
        } else {
            source.sendSystemMessage(Component.literal("[WebCTC] Sorry! This command can only be executed by player."))
        }
    }

    /** "URL: " + the clickable access URL (1.7.10 ChatComponentText with an OPEN_URL click event) */
    private fun urlMessage(path: String): Component {
        val isHttps = WebCTCConfig.accessUrl.startsWith("https://")
        val port = WebCTCConfig.accessPort
        val origin = buildString {
            append(WebCTCConfig.accessUrl)
            if (!(port == 80 && !isHttps || port == 443 && isHttps)) append(":$port")
        }
        val urlText = "$origin$path"
        val url = Component.literal(urlText).withStyle { it.withClickEvent(ClickEvent(ClickEvent.Action.OPEN_URL, urlText)) }
        return Component.literal("URL: ").append(url)
    }

    override fun addTabCompletionOptions(source: CommandSourceStack, args: Array<String>): List<String>? {
        return when (args.size) {
            1 -> listOf("auth", "swagger", "waypoint").filter { it.startsWith(args[0]) }
            2 -> if (args[0] == "waypoint") listOf("create", "delete").filter { it.startsWith(args[1]) } else null
            3 -> if (args[1] == "delete") WayPointCacheData.wayPointCache.keys.filter { it.startsWith(args[2]) } else null
            else -> null
        }
    }
}
