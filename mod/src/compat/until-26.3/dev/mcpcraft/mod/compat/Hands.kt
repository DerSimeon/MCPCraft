package dev.mcpcraft.mod.compat

import net.minecraft.client.multiplayer.MultiPlayerGameMode
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.InteractionHand

fun LocalPlayer.swingAttack() = swing(InteractionHand.MAIN_HAND)
fun LocalPlayer.swingUse() = swing(InteractionHand.MAIN_HAND)

@Suppress("UnusedReceiverParameter")
fun MultiPlayerGameMode.dropHeld(player: LocalPlayer, all: Boolean) {
    player.drop(all)
}
