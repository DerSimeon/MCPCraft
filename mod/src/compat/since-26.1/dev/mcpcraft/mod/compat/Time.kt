package dev.mcpcraft.mod.compat

import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState

fun Level.timeOfDay(): Long = defaultClockTime

fun BlockState.propertyMap(): Map<String, String> = buildMap { this@propertyMap.values.forEach { put(it.property().name, it.valueName()) } }

fun Entity.scoreboardTags(): Set<String> = entityTags()
