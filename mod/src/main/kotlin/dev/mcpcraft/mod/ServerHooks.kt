package dev.mcpcraft.mod

import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import java.util.concurrent.CopyOnWriteArrayList

/** Called by the mixins on the server thread. */
object ServerHooks {
    /** Called at the end of every server tick until they return false. */
    val tickers = CopyOnWriteArrayList<(MinecraftServer) -> Boolean>()

    fun tick(server: MinecraftServer) {
        McpCraft.server = server
        tickers.removeIf { !it(server) }
    }

    fun stopping(server: MinecraftServer) {
        if (McpCraft.server === server) McpCraft.server = null
        tickers.clear()
    }

    private val events get() = McpCraft.events

    fun joined(player: ServerPlayer) = events.emit("player_join", "player" to player.name.string)
    fun left(player: ServerPlayer) = events.emit("player_leave", "player" to player.name.string)

    fun chat(sender: ServerPlayer?, message: Component) {
        // A client hears its own server's chat already.
        if (McpCraft.client == null) recordChat(sender?.let { "player:${it.name.string}" } ?: "server", message.string)
    }

    fun systemMessage(message: Component) {
        if (McpCraft.client == null) recordChat("server", message.string)
    }

    fun recordChat(source: String, text: String) {
        McpCraft.chat.emit("chat", "source" to source, "text" to text)
        events.emit("chat", "source" to source, "text" to text)
    }

    fun hurt(entity: LivingEntity, source: DamageSource, amount: Float) {
        // Mobs hurting each other would push everything else out of the log.
        if (entity !is Player && source.entity !is Player) return
        events.emit(
            if (entity is Player) "player_damage" else "entity_damage",
            "uuid" to entity.uuid.toString(), "type" to entity.typeId, "name" to entity.name.string,
            "amount" to amount, "health" to entity.health, "cause" to source.msgId, "attacker" to source.entity?.name?.string,
        )
    }

    fun died(entity: LivingEntity, source: DamageSource) {
        if (entity.level().isClientSide) return
        events.emit(
            if (entity is Player) "player_death" else "entity_death",
            "uuid" to entity.uuid.toString(), "type" to entity.typeId, "name" to entity.name.string,
            "pos" to entity.position().json(), "cause" to source.msgId, "attacker" to source.entity?.name?.string,
        )
    }

    fun spawned(entity: Entity) {
        if (entity is LivingEntity && entity !is Player) {
            events.emit("entity_spawn", "uuid" to entity.uuid.toString(), "type" to entity.typeId, "pos" to entity.position().json())
        }
    }
}
