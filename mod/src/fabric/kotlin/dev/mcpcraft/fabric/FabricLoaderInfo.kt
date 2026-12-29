package dev.mcpcraft.fabric

import dev.mcpcraft.mod.Loader
import dev.mcpcraft.mod.ModInfo
import net.fabricmc.loader.api.FabricLoader

fun fabricLoader(): Loader {
    val fabric = FabricLoader.getInstance()
    return Loader("fabric", fabric.getModContainer("fabricloader").get().metadata.version.friendlyString, fabric.gameDir, fabric.configDir) {
        fabric.allMods.map { ModInfo(it.metadata.id, it.metadata.name, it.metadata.version.friendlyString) }
    }
}
