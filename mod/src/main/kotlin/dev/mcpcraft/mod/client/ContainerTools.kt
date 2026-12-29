package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.JobFailed
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.fullId
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.block
import dev.mcpcraft.mod.compat.clickSlot
import dev.mcpcraft.mod.compat.openScreen
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.tools.currentMemory
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.inventory.ResultSlot

/** The block whose menu is open, so its contents can be remembered. */
private var opened: BlockPos? = null

fun registerContainerTools(tools: ToolRegistry) = tools.group("agent") {
    tool("open_container", ACT, "Opens a chest, furnace or other block with a menu in reach, lists what it holds and remembers it.", { position() }, untrusted = true) { a ->
        if (ClientGame.paused) fail("paused", "The player paused the AI.")
        McpCraft.jobs.holdBody {
            try {
                Body.open(a.block())
            } catch (e: JobFailed) {
                throw dev.mcpcraft.core.ToolError("cannot_open", e.message!!).apply { initCause(e) }
            }
            opened = a.block()
            ClientGame.withPlayer { mc, p -> contents(mc, p) }
        }
    }

    tool("container_transfer", ACT, "Moves items between the open container and your inventory, whole stacks at a time: all of them, or one item id until count is reached.", {
        choice("direction", "take", "put"); string("item", optional = true); int("count", 1..10_000, optional = true)
    }, untrusted = true) { a ->
        ClientGame.act { mc, p ->
            if (p.containerMenu === p.inventoryMenu) fail("no_container", "No container is open; call open_container.")
            val item = a.strOrNull("item")?.let(::fullId)
            val moved = sortedMapOf<String, Int>()
            for (slot in p.containerMenu.slots) {
                if (moved.values.sum() >= (a.intOrNull("count") ?: Int.MAX_VALUE)) break
                if ((slot.container === p.inventory) == (a.str("direction") == "take") || slot is ResultSlot || !slot.hasItem()) continue
                val id = slot.item.id
                if (item != null && id != item) continue
                val before = slot.item.count
                mc.gameMode!!.clickSlot(p.containerMenu.containerId, slot.index, 0, "QUICK_MOVE", p)
                val gone = before - if (slot.hasItem() && slot.item.id == id) slot.item.count else 0
                if (gone > 0) moved.merge(id, gone, Int::plus)
            }
            contents(mc, p).apply { add("moved", dev.mcpcraft.core.json(moved)) }
        }
    }

    tool("close_container", STEER, "Closes the open container.") {
        ClientGame.withPlayer { mc, p -> if (p.containerMenu !== p.inventoryMenu || mc.openScreen != null) p.closeContainer() }
        opened = null
        obj("closed" to true)
    }
}

private fun contents(mc: Minecraft, p: LocalPlayer): JsonObject {
    val slots = p.containerMenu.slots.filter { it.container !== p.inventory }
    val filled = slots.filter { it.hasItem() }
    opened?.let { pos -> currentMemory().recordContainer(Scan.place(p.level(), pos), p.level().getBlockState(pos).id, filled.groupingBy { it.item.id }.fold(0) { n, s -> n + s.item.count }) }
    return obj("title" to mc.openScreen?.title?.string, "size" to slots.size, "items" to filled.map { s -> s.item.json().apply { addProperty("slot", s.index) } })
}
