package dev.mcpcraft.mod

import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.compat.operatorSource
import net.minecraft.commands.CommandSource
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3

class CommandResult(val success: Boolean, val value: Int, val output: List<String>) {
    fun json() = obj("success" to success, "result" to value, "output" to output)
    fun orFail(): CommandResult = if (success) this else fail("command_failed", output.joinToString(" ").ifEmpty { "The command did nothing." })
}

/** Runs a command as an operator and collects what it answers. Server thread only. */
fun MinecraftServer.run(command: String, level: ServerLevel = level(null)): CommandResult {
    if (command.any { it == '\n' || it == '\r' }) badRequest("A command is one line.")
    val output = mutableListOf<String>()
    var success = false
    var value = 0
    val listener = object : CommandSource {
        override fun sendSystemMessage(message: Component) {
            output += message.string
        }
        override fun acceptsSuccess() = true
        override fun acceptsFailure() = true
        override fun shouldInformAdmins() = false
    }
    val source = operatorSource(listener, localPlayer()?.position() ?: Vec3.ZERO, level)
        .withCallback { ok, result -> success = success || ok; value = result }
    commands.performPrefixedCommand(source, command)
    return CommandResult(success, value, output)
}
