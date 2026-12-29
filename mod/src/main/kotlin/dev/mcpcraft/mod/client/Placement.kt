package dev.mcpcraft.mod.client

import dev.mcpcraft.core.BlockSpec
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.spec
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.BlockTags
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import kotlin.math.abs

/**
 * Finds the click that puts the held block into a cell with given properties. Facing, half and hinge
 * follow from the view and the clicked spot, so every click in reach is tried against the block's own
 * placement rules. Render thread only. Adapted from mcpfabric's PlacementPlanner (MIT).
 */
class Placement private constructor(val click: Click?, val problem: String?, val reachable: Set<String>) {
    class Click(val hit: BlockHitResult, val yaw: Float, val pitch: Float)

    companion object {
        private val YAWS = floatArrayOf(0f, 90f, 180f, -90f)
        private val PITCHES = floatArrayOf(0f, 90f, -90f)
        private val SPOTS = doubleArrayOf(0.25, 0.75)
        private val USED_INSTEAD = Regex("crafting_table|lever|anvil|stonecutter|grindstone|loom|cartography_table|repeater|comparator|note_block|cake|respawn_anchor|composter|flower_pot|potted_|bell")

        fun plan(p: LocalPlayer, target: BlockPos, wanted: BlockSpec): Placement {
            val item = p.mainHandItem.item as? BlockItem ?: badRequest("The main hand holds no block. Select the item for ${wanted.id} first.")
            val level = p.level()
            fun problem(code: String, reachable: Set<String> = emptySet()) = Placement(null, code, reachable)
            if (!level.getBlockState(target).canBeReplaced()) return problem("OCCUPIED")
            val supports = Direction.entries.filter { face -> target.relative(face.opposite).let { !level.getBlockState(it).isAir && !usedInstead(level, it) } }
            if (supports.isEmpty()) return problem("NO_SUPPORT")
            val near = supports.filter { p.isWithinBlockInteractionRange(target.relative(it.opposite), 0.0) }
            if (near.isEmpty()) return problem("OUT_OF_REACH")

            val yaw = p.yRot
            val pitch = p.xRot
            val reachable = linkedSetOf<String>()
            val matches = mutableListOf<Click>()
            try {
                for (click in near.flatMap { clicks(target.relative(it.opposite), it) }) {
                    p.yRot = click.yaw
                    p.xRot = click.pitch
                    val state = predict(p, item, click.hit, target)?.spec ?: continue
                    reachable += state.toString()
                    if (wanted.matches(state)) matches += click
                }
            } finally {
                p.yRot = yaw
                p.xRot = pitch
            }
            val best = matches.minByOrNull { abs(Mth.wrapDegrees(it.yaw - yaw)) + abs(it.pitch - pitch) }
            return if (best != null) Placement(best, null, reachable) else problem(if (reachable.isEmpty()) "CANNOT_PLACE" else "NO_CLICK_GIVES_THAT_STATE", reachable)
        }

        private fun predict(p: LocalPlayer, item: BlockItem, hit: BlockHitResult, target: BlockPos): BlockState? {
            val context = item.updatePlacementContext(BlockPlaceContext(p, InteractionHand.MAIN_HAND, p.mainHandItem, hit)) ?: return null
            if (!context.canPlace() || context.clickedPos != target) return null
            return stateFor(item, context)?.takeIf { it.canSurvive(context.level, target) && context.level.isUnobstructed(it, target, CollisionContext.of(p)) }
        }

        /** Torches, signs and heads also register a wall variant, chosen by where the player looks. */
        private fun stateFor(item: BlockItem, context: BlockPlaceContext): BlockState? {
            val blocks = LinkedHashMap<Block, Item>().also { item.registerBlocks(it, item) }
            val wall = blocks.keys.lastOrNull { it != item.block } ?: return item.block.getStateForPlacement(context)
            val attached = if ("hanging" in item.block.defaultBlockState().id) Direction.UP else Direction.DOWN
            return context.nearestLookingDirections.asSequence().filter { it != attached.opposite }
                .mapNotNull { (if (it == attached) item.block else wall).getStateForPlacement(context) }
                .firstOrNull { it.canSurvive(context.level, context.clickedPos) }
        }

        private fun clicks(against: BlockPos, face: Direction): List<Click> = spots(against, face).flatMap { spot ->
            YAWS.flatMap { yaw -> PITCHES.map { pitch -> Click(BlockHitResult(spot, face, against, false), yaw, pitch) } }
        }

        private fun spots(pos: BlockPos, face: Direction): List<Vec3> {
            val center = Vec3.atCenterOf(pos).add(face.stepX * 0.5, face.stepY * 0.5, face.stepZ * 0.5)
            return SPOTS.flatMap { a ->
                SPOTS.map { b ->
                    when (face.axis) {
                        Direction.Axis.X -> Vec3(center.x, pos.y + a, pos.z + b)
                        Direction.Axis.Y -> Vec3(pos.x + a, center.y, pos.z + b)
                        else -> Vec3(pos.x + b, pos.y + a, center.z)
                    }
                }
            }
        }

        /** Blocks a click would open or switch instead of building against. */
        private fun usedInstead(level: Level, pos: BlockPos): Boolean {
            val state = level.getBlockState(pos)
            return level.getBlockEntity(pos) != null || USED_INSTEAD.containsMatchIn(state.id) ||
                listOf(BlockTags.DOORS, BlockTags.TRAPDOORS, BlockTags.FENCE_GATES, BlockTags.BUTTONS, BlockTags.BEDS).any { state.`is`(it) }
        }
    }
}
