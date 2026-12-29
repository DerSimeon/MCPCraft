package dev.mcpcraft.fabric

import dev.mcpcraft.mod.McpCraft
import net.fabricmc.api.DedicatedServerModInitializer

class FabricServer : DedicatedServerModInitializer {
    override fun onInitializeServer() = McpCraft.start(fabricLoader(), null)
}
