package org.webctc.command

import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import org.webctc.railgroup.RailGroupData
import kotlin.uuid.Uuid

object CommandRailGroup : LegacyCommand() {
    override val name = "railgroup"

    fun getCommandUsage() = "/railgroup setsignal {UUID} {SignalLevel}"

    override fun processCommand(source: CommandSourceStack, args: Array<String>) {
        if (args.size > 1) {
            when (args[0].lowercase()) {
                "setsignal" -> {
                    if (args.size == 3) {
                        val uuid = Uuid.parse(args[1])
                        val signal = args[2].toInt()
                        RailGroupData.setSignal(uuid, signal)
                        source.sendSystemMessage(Component.literal("[RailGroup] Set signal: $signal to uuid: $uuid"))
                    }
                }
            }
        }
    }

    override fun addTabCompletionOptions(source: CommandSourceStack, args: Array<String>): List<String>? {
        return if (args.size == 1) listOf("setsignal") else null
    }
}
