package dev.mcpcraft.neoforge

import dev.mcpcraft.mod.Loader
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.ModInfo
import dev.mcpcraft.mod.client.ClientGame
import net.neoforged.api.distmarker.Dist
import net.neoforged.fml.ModList
import net.neoforged.fml.common.Mod
import net.neoforged.fml.loading.FMLPaths

@Mod("mcpcraft")
class NeoForgeMain(dist: Dist) {
    init {
        val mods = { ModList.get().mods.map { ModInfo(it.modId, it.displayName, it.version.toString()) } }
        val version = ModList.get().getModContainerById("neoforge").get().modInfo.version.toString()
        // ClientGame loads client classes, so a dedicated server must not touch it.
        McpCraft.start(Loader("neoforge", version, FMLPaths.GAMEDIR.get(), FMLPaths.CONFIGDIR.get(), mods), if (dist.isClient) ClientGame else null)
    }
}
