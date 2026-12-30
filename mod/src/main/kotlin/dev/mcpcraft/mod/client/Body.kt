package dev.mcpcraft.mod.client

import dev.mcpcraft.core.BlockSpec
import dev.mcpcraft.core.Cell
import dev.mcpcraft.core.JobFailed
import dev.mcpcraft.core.NavOptions
import dev.mcpcraft.mod.compat.swingUse
import dev.mcpcraft.mod.id
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.EnderChestBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

/** What jobs do with the player, step by step. Every call blocks the job's thread, never the game's. */
object Body {
    fun <T> body(action: (LocalPlayer) -> T): T {
        if (ClientGame.paused) throw JobFailed("the player paused the AI")
        return ClientGame.withPlayer { _, p -> if (p.isAlive) action(p) else throw JobFailed("the player died") }
    }

    /** Walks there; returns how it ended ("reached" when it worked). */
    fun walk(to: Cell, reach: Double, options: NavOptions = NavOptions(), sprint: Boolean = true, seconds: Int = 600): String =
        body { p -> Navigator.start(p, Navigator.Trip(to, reach, options, sprint, seconds * 20)) }.get()

    /** Digs a block in reach with the best hotbar tool; returns "broken" when it worked. */
    fun dig(pos: BlockPos): String = body { p ->
        Bot.selectTool(p, p.level().getBlockState(pos))
        Bot.startMining(p, pos, 1_200)
    }.get()

    /** Walks over items lying within [radius] of [around], with [dig] through walls too. Drops fall first and cannot be taken for half a second. */
    fun pickUp(around: BlockPos, radius: Double, dig: Boolean = false) {
        val seconds = if (dig) 30 else 6
        val end = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < end) {
            val drop = body { p -> p.level().getEntitiesOfClass(ItemEntity::class.java, AABB(around).inflate(radius)) { it.isAlive }.minByOrNull { it.distanceTo(p) }?.blockPosition()?.cell() } ?: break
            // Digging to an item that cannot be reached would only make holes.
            if (walk(drop, 0.9, NavOptions(dig = dig, pillar = false), seconds = seconds) != "reached" && dig) break
            Thread.sleep(200)
        }
        Thread.sleep(100) // the inventory follows the item's disappearance
    }

    /** Takes [item] into the hand, from the main inventory or, in creative, from nowhere. */
    fun hold(item: String): Boolean = body { p ->
        val inventory = p.inventory
        val slot = (0..35).find { inventory.getItem(it).id == item && !inventory.getItem(it).isEmpty }
        val game = net.minecraft.client.Minecraft.getInstance()
        when {
            slot == null && p.abilities.instabuild -> {
                val stack = ItemStack(BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(item)))
                inventory.setItem(inventory.selectedSlot, stack)
                game.gameMode!!.handleCreativeModeItemAdd(stack, 36 + inventory.selectedSlot)
                !stack.isEmpty
            }
            slot == null -> false
            slot <= 8 -> { inventory.selectedSlot = slot; true }
            else -> { swapSlots(game, p, slot, inventory.selectedSlot); true }
        }
    }

    /** Places the held block in reach; returns null when it is there, else the problem. */
    fun place(target: BlockPos, wanted: BlockSpec): String? {
        val result = placeAt(target, wanted, ::body)
        return if (result["placed"].asBoolean) null else result["problem"]?.asString ?: "REFUSED"
    }

    /** Opens the menu of a block in reach. */
    fun open(pos: BlockPos) {
        body { p ->
            val state = p.level().getBlockState(pos)
            if (state.getMenuProvider(p.level(), pos) == null && p.level().getBlockEntity(pos) !is net.minecraft.world.MenuProvider && state.block !is EnderChestBlock) throw JobFailed("${state.id} at ${pos.toShortString()} has no menu")
            if (!p.isWithinBlockInteractionRange(pos, 0.0)) throw JobFailed("the block at ${pos.toShortString()} is out of reach")
            Bot.lookAt(p, Vec3.atCenterOf(pos))
            val face = Direction.getApproximateNearest(p.eyePosition.subtract(Vec3.atCenterOf(pos)))
            net.minecraft.client.Minecraft.getInstance().gameMode!!.useItemOn(p, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atCenterOf(pos).relative(face, 0.5), face, pos, false))
            p.swingUse()
        }
        if (!waitFor(3_000) { body { p -> p.containerMenu !== p.inventoryMenu } }) throw JobFailed("the menu did not open; something may block the lid")
        Thread.sleep(150) // contents follow right after the menu
    }

    fun close() = body { p -> p.closeContainer() }
}
