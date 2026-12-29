package dev.mcpcraft.mod.compat

import net.minecraft.client.multiplayer.MultiPlayerGameMode
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.InteractionHand

fun LocalPlayer.swingAttack() {
    swing(InteractionHand.MAIN_HAND, mainHandItem.attackAnimation, false)
}

fun LocalPlayer.swingUse() {
    swing(InteractionHand.MAIN_HAND, mainHandItem.interactAnimation, false)
}

fun MultiPlayerGameMode.dropHeld(player: LocalPlayer, all: Boolean) = dropItem(player, all)
