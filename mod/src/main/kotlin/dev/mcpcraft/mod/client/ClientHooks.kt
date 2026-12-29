package dev.mcpcraft.mod.client

import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.ServerHooks
import dev.mcpcraft.mod.compat.addLocal
import dev.mcpcraft.mod.compat.chat
import dev.mcpcraft.mod.json
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/** Called by the client mixins on the render thread. */
object ClientHooks {
    val mining: Boolean get() = Bot.miningAt != null

    private var health = -1f
    private var world: String? = null

    fun frame() = FrameTimes.record()

    fun tick() {
        val mc = Minecraft.getInstance()
        Bot.tick(mc)
        rememberWorld(mc)
        val now = ClientGame.worldId
        if (now != world) {
            if (world != null) McpCraft.events.emit("left_world", "world" to world)
            world = now
            health = -1f
        }
        val player = mc.player ?: return
        Recorder.tick(player)
        if (health >= 0 && player.health != health) {
            McpCraft.events.emit("self_health", "health" to player.health, "change" to player.health - health, "food" to player.foodData.foodLevel)
            if (player.health <= 0) McpCraft.events.emit("self_death", "pos" to player.position().json())
        }
        health = player.health
    }

    fun chat(source: String, message: Component) = ServerHooks.recordChat(source, message.string)

    fun sentChat(message: String) = Recorder.sentChat(message)

    /** Handles `/mcpcraft pause|resume|stop`; false leaves the command to the server. */
    fun command(command: String): Boolean {
        val words = command.trim().split(' ')
        if (words[0] != "mcpcraft") return false
        val answer = when (words.getOrNull(1)) {
            "pause" -> { ClientGame.pause(true); "AI paused. /mcpcraft resume lets it act again." }
            "resume" -> { ClientGame.pause(false); "AI may act again." }
            "stop" -> { ClientGame.stopEverything(); "Stopped what the AI was doing." }
            else -> "Usage: /mcpcraft pause, resume or stop. The AI is ${if (ClientGame.paused) "paused" else "active"}."
        }
        Minecraft.getInstance().chat.addLocal(Component.literal("[MCPCraft] $answer"))
        return true
    }
}
