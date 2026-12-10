package org.webctc.command

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider

/**
 * 1.7.10 CommandBase on Brigadier: `/<name> <args...>` with the arguments split at spaces as 1.7.10 did, the same tab
 * completion lists, and CommandBase's default permission level 4 (operators).
 */
abstract class LegacyCommand {
    abstract val name: String

    abstract fun processCommand(source: CommandSourceStack, args: Array<String>)

    abstract fun addTabCompletionOptions(source: CommandSourceStack, args: Array<String>): List<String>?

    open val requiredPermissionLevel = 4

    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        dispatcher.register(
            Commands.literal(name)
                .requires { it.hasPermission(requiredPermissionLevel) }
                .executes { run(it, "") }
                .then(
                    Commands.argument("args", StringArgumentType.greedyString())
                        .suggests { ctx, builder ->
                            val input = builder.remaining
                            val args = input.split(" ").toTypedArray()
                            val start = builder.start + input.lastIndexOf(' ') + 1
                            val last = builder.createOffset(start)
                            SharedSuggestionProvider.suggest(addTabCompletionOptions(ctx.source, args) ?: emptyList(), last)
                        }
                        .executes { run(it, StringArgumentType.getString(it, "args")) }
                )
        )
    }

    private fun run(ctx: CommandContext<CommandSourceStack>, input: String): Int {
        val args = if (input.isEmpty()) emptyArray() else input.split(" ").dropLastWhile { it.isEmpty() }.toTypedArray()
        processCommand(ctx.source, args)
        return 1
    }
}
