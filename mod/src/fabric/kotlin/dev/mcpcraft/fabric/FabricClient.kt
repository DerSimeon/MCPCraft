package dev.mcpcraft.fabric

import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.client.ClientGame
import net.fabricmc.api.ClientModInitializer

class FabricClient : ClientModInitializer {
    override fun onInitializeClient() = McpCraft.start(fabricLoader(), ClientGame)
}
