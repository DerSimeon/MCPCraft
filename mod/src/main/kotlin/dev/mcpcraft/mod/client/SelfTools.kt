package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.compat.addLocal
import dev.mcpcraft.mod.compat.chat
import dev.mcpcraft.mod.compat.showOverlay
import dev.mcpcraft.mod.equipmentJson
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.tools.effectJson
import net.minecraft.network.chat.Component

/** The player's own state, and talking to them and to others. */
fun registerSelfTools(tools: ToolRegistry) {
    tools.group("player") {
        tool("get_self", READ, "Your player: position, view, motion, health, food, air, experience, game mode, dimension and selected slot.") {
            ClientGame.withPlayer { mc, p ->
                obj(
                    "name" to p.name.string, "uuid" to p.uuid.toString(), "pos" to p.position().json(), "blockPos" to p.blockPosition().json(), "eye" to p.eyePosition.json(),
                    "dimension" to p.level().id, "yaw" to p.yRot, "pitch" to p.xRot, "motion" to p.deltaMovement.json(),
                    "health" to p.health, "maxHealth" to p.maxHealth, "food" to p.foodData.foodLevel, "saturation" to p.foodData.saturationLevel, "air" to p.airSupply,
                    "level" to p.experienceLevel, "gameMode" to mc.gameMode?.playerMode?.getName(), "onGround" to p.onGround(), "inWater" to p.isInWater, "inLava" to p.isInLava,
                    "sneaking" to p.isShiftKeyDown, "sprinting" to p.isSprinting, "usingItem" to p.isUsingItem,
                    "selectedSlot" to p.inventory.selectedSlot, "heldItem" to p.mainHandItem.takeIf { !it.isEmpty }?.json(),
                    "blockReach" to p.blockInteractionRange(), "entityReach" to p.entityInteractionRange(),
                    "windowFocused" to mc.isWindowActive, "tick" to p.tickCount,
                )
            }
        }
        tool("get_inventory", READ, "Your inventory: slots 0-8 are the hotbar, 9-35 the main part, 36-39 armor (feet to head), 40 the offhand. Empty slots are left out.", untrusted = true) {
            ClientGame.withPlayer { _, p ->
                val slots = (0..40).filter { !p.inventory.getItem(it).isEmpty }
                obj("selectedSlot" to p.inventory.selectedSlot, "freeSlot" to p.inventory.freeSlot, "items" to slots.map { i -> p.inventory.getItem(i).json().apply { addProperty("slot", i) } })
            }
        }
        tool("get_equipment", READ, "What you wear and hold.", untrusted = true) { ClientGame.withPlayer { _, p -> p.equipmentJson() } }
        tool("get_status_effects", READ, "Your active status effects.") { ClientGame.withPlayer { _, p -> obj("effects" to p.activeEffects.map(::effectJson)) } }
    }

    tools.group("chat") {
        tool("send_chat", ACT, "Sends a chat message as your player. A leading / runs a command as the player, which needs enableCommands.", { string("message", max = 256) }, openWorld = true) { a ->
            val text = a.str("message")
            if (text.startsWith("/")) McpCraft.config.requireGroup("command")
            ClientGame.act { _, p -> if (text.startsWith("/")) p.connection.sendCommand(text.drop(1)) else p.connection.sendChat(text) }
            obj("sent" to true)
        }
        tool("show_message", ACT, "Shows only your player a message, in chat or above the hotbar. Works while they paused the AI; nobody else sees it.", {
            string("text", max = 512); bool("actionBar", default = false)
        }) { a ->
            val line = Component.literal("[AI] " + a.str("text").replace("\u00a7", ""))
            ClientGame.withPlayer { mc, _ -> if (a.bool("actionBar")) mc.showOverlay(line) else mc.chat.addLocal(line) }
            obj("shown" to true)
        }
    }
}
