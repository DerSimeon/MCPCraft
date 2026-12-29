package dev.mcpcraft.mod.compat

import net.minecraft.client.gui.components.ChatComponent
import net.minecraft.client.multiplayer.MultiPlayerGameMode
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.phys.EntityHitResult

fun ChatComponent.addLocal(line: Component) = addMessage(line)

/** @param kind PICKUP, QUICK_MOVE, SWAP or THROW */
fun MultiPlayerGameMode.clickSlot(menu: Int, slot: Int, button: Int, kind: String, player: LocalPlayer) =
    handleInventoryMouseClick(menu, slot, button, ClickType.valueOf(kind), player)

fun MultiPlayerGameMode.useEntity(player: LocalPlayer, hit: EntityHitResult): InteractionResult {
    val at = interactAt(player, hit.entity, hit, InteractionHand.MAIN_HAND)
    return if (at.consumesAction()) at else interact(player, hit.entity, InteractionHand.MAIN_HAND)
}
