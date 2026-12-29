package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Cell
import dev.mcpcraft.core.Ground
import dev.mcpcraft.core.NavBlock
import dev.mcpcraft.mod.id
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.BlockTags
import net.minecraft.tags.FluidTags
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.FallingBlock
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.ceil
import kotlin.math.max

fun Cell.block() = BlockPos(x, y, z)
fun BlockPos.cell() = Cell(x, y, z)

/** The world around [player] as the path planner sees it. One search's snapshot; render thread only. */
class NavView(private val player: LocalPlayer) : (Cell) -> NavBlock {
    private val level = player.level()
    private val cells = HashMap<Cell, NavBlock>()
    private val ticks = HashMap<BlockState, Double?>()

    override fun invoke(cell: Cell): NavBlock = cells.getOrPut(cell) { classify(cell.block()) }

    private fun classify(pos: BlockPos): NavBlock {
        if (level.isOutsideBuildHeight(pos) || !level.isLoaded(pos)) return NavBlock(Ground.UNKNOWN)
        val s = level.getBlockState(pos)
        val shape = s.getCollisionShape(level, pos)
        val height = if (shape.isEmpty) 0.0 else shape.max(Direction.Axis.Y)
        return when {
            s.fluidState.`is`(FluidTags.LAVA) -> NavBlock(Ground.LAVA)
            DANGER.containsMatchIn(s.id) -> NavBlock(Ground.DANGER)
            s.`is`(BlockTags.CLIMBABLE) && "scaffolding" !in s.id -> NavBlock(Ground.CLIMB)
            s.`is`(BlockTags.WOODEN_DOORS) || s.`is`(BlockTags.FENCE_GATES) -> NavBlock(Ground.DOOR)
            // Carpets and thin snow are walked over like nothing.
            height <= 0.2 -> if (s.fluidState.`is`(FluidTags.WATER)) NavBlock(Ground.WATER) else NavBlock(Ground.OPEN, replaceable = s.canBeReplaced())
            // Machines and storage are never dug, nor blocks that leave water behind.
            s.block is DoorBlock || s.hasBlockEntity() || !s.fluidState.isEmpty || s.id == "minecraft:ice" -> NavBlock(if (height > 1) Ground.TALL else Ground.SOLID)
            else -> NavBlock(if (height > 1) Ground.TALL else Ground.SOLID, digTicks(s, pos), s.block is FallingBlock)
        }
    }

    private fun digTicks(s: BlockState, pos: BlockPos): Double? = ticks.getOrPut(s) {
        val hardness = s.getDestroySpeed(level, pos)
        if (hardness < 0) return@getOrPut null
        (0..8).minOf { slot ->
            val stack = player.inventory.getItem(slot)
            val harvests = !s.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(s)
            ceil(hardness * (if (harvests) 30.0 else 100.0) / max(1f, stack.getDestroySpeed(s)))
        }
    }

    companion object {
        private val DANGER = Regex(":(soul_)?fire$|magma_block|cactus|sweet_berry_bush|powder_snow|cobweb|wither_rose|pointed_dripstone|campfire")
        private val PILLAR = Regex(":(cobblestone|cobbled_deepslate|dirt|netherrack|andesite|diorite|granite|tuff|blackstone)$")

        fun canPillarWith(stack: ItemStack) = !stack.isEmpty && PILLAR.containsMatchIn(stack.id)
        fun pillarBlocks(player: LocalPlayer) = (0..8).map(player.inventory::getItem).filter(::canPillarWith).sumOf { it.count }
    }
}
