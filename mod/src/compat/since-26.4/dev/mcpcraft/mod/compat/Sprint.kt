package dev.mcpcraft.mod.compat

import net.minecraft.server.MinecraftServer

fun MinecraftServer.stopTickSprint(): Boolean = tickRateManager().stopSprinting(createCommandSourceStack()!!)
