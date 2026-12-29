package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.compat.clickSlot
import dev.mcpcraft.mod.json
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer

private const val SLOT = "0-8 hotbar, 9-35 main, 36-39 armor from feet to head, 40 offhand."

fun registerInventoryTools(tools: ToolRegistry) = tools.group("inventory") {
    tool("select_hotbar_slot", STEER, "Selects the held item.", { int("slot", 0..8) }) { a ->
        ClientGame.act { _, p ->
            p.inventory.selectedSlot = a.int("slot")
            obj("selectedSlot" to p.inventory.selectedSlot, "heldItem" to p.mainHandItem.takeIf { !it.isEmpty }?.json())
        }
    }

    tool("drop_slot", ACT, "Drops what is in an inventory slot.", { int("slot", 0..40, SLOT); bool("wholeStack", default = true) }) { a ->
        ClientGame.act { mc, p ->
            val before = p.inventory.getItem(a.int("slot")).copy()
            if (before.isEmpty) fail("empty", "Slot ${a.int("slot")} is empty.")
            click(mc, p, a.int("slot"), if (a.bool("wholeStack")) 1 else 0, "THROW")
            obj("dropped" to before.json(), "left" to p.inventory.getItem(a.int("slot")).count)
        }
    }

    tool("swap_slots", STEER, "Swaps the contents of two inventory slots. Armor slots only take fitting armor.", { int("slotA", 0..40, SLOT); int("slotB", 0..40, SLOT) }) { a ->
        ClientGame.act { mc, p ->
            swapSlots(mc, p, a.int("slotA"), a.int("slotB"))
            fun item(slot: String) = p.inventory.getItem(a.int(slot)).takeIf { !it.isEmpty }?.json()
            obj("slotA" to item("slotA"), "slotB" to item("slotB"))
        }
    }
}

fun swapSlots(mc: Minecraft, p: LocalPlayer, a: Int, b: Int) {
    if (a == b) return
    // Swapping with a hotbar slot is one click; the number keys do the same.
    if (b in 0..8) return click(mc, p, a, b, "SWAP")
    if (a in 0..8) return click(mc, p, b, a, "SWAP")
    click(mc, p, a, 0, "SWAP")
    click(mc, p, b, 0, "SWAP")
    click(mc, p, a, 0, "SWAP")
}

private fun click(mc: Minecraft, p: LocalPlayer, slot: Int, button: Int, kind: String) {
    if (p.containerMenu !== p.inventoryMenu) fail("container_open", "A container is open. Use container_transfer, or close_container first.")
    val menuSlot = when (slot) {
        in 0..8 -> 36 + slot
        in 36..39 -> 8 - (slot - 36)
        40 -> 45
        else -> slot
    }
    mc.gameMode!!.clickSlot(p.inventoryMenu.containerId, menuSlot, button, kind, p)
}
