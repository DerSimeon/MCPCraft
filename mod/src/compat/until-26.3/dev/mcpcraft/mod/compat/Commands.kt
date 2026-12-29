package dev.mcpcraft.mod.compat

import net.minecraft.commands.CommandSource
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.permissions.LevelBasedPermissionSet
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3

fun operatorSource(output: CommandSource, position: Vec3, level: ServerLevel) = CommandSourceStack(
    output, position, Vec2.ZERO, level, LevelBasedPermissionSet.OWNER, "MCPCraft", Component.literal("MCPCraft"), level.server, null,
)
