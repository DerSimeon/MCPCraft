package dev.mcpcraft.mod.compat

import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.Property

fun Level.timeOfDay(): Long = dayTime

@Suppress("UNCHECKED_CAST")
fun BlockState.propertyMap(): Map<String, String> =
    values.entries.associate { (k, v) -> k.name to (k as Property<Comparable<Any>>).getName(v as Comparable<Any>) }

fun Entity.scoreboardTags(): Set<String> = tags
