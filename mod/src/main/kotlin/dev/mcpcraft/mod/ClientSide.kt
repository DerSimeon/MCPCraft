package dev.mcpcraft.mod

import com.google.gson.JsonObject
import dev.mcpcraft.core.Resource
import dev.mcpcraft.core.ToolRegistry
import net.minecraft.util.thread.BlockableEventLoop
import net.minecraft.world.level.Level
import java.util.UUID

/** The client half; absent on a dedicated server, where its classes must never load. */
interface ClientSide {
    val thread: BlockableEventLoop<*>?
    val level: Level?
    val playerId: UUID?
    /** Changes when the player joins another world. */
    val worldId: String?
    val resources: List<Resource>
    fun register(tools: ToolRegistry)
    /** Lets go of everything the bot holds or does. */
    fun release()
    fun status(): JsonObject
    fun diagnostic(): JsonObject
}
