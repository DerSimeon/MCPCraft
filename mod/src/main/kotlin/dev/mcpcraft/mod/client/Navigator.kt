package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.Cell
import dev.mcpcraft.core.Move
import dev.mcpcraft.core.NavOptions
import dev.mcpcraft.core.NavPlanner
import dev.mcpcraft.core.Step
import dev.mcpcraft.core.ToolError
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.compat.propertyMap
import dev.mcpcraft.mod.compat.swingUse
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import java.util.concurrent.CompletableFuture
import kotlin.math.abs
import kotlin.math.hypot

/** Walks the player along planned paths, one client tick at a time. Render thread only. */
object Navigator {
    private const val STEP_TICKS = 60
    private const val MAX_REPLANS = 6
    private const val LOOK_AHEAD = 3

    class Trip(val goal: Cell, val reach: Double, val options: NavOptions, val sprint: Boolean, var ticksLeft: Int) {
        val done = CompletableFuture<String>()
        var steps: List<Step> = emptyList()
        var index = 0
        var stepTicks = 0
        var replans = 0
        var state = "walking"
        var doorUsed = false
        var closest = Double.MAX_VALUE
    }

    private var trip: Trip? = null
    val active: Boolean get() = trip?.state == "walking"

    /** Starts a trip; its future gives reached, no_path, stuck, timeout or stopped. */
    fun start(player: LocalPlayer, next: Trip): CompletableFuture<String> {
        end("stopped")
        trip = next
        plan(player, next)
        return next.done
    }

    fun end(result: String) {
        val t = trip?.takeIf { it.state == "walking" } ?: return
        t.state = result
        t.done.complete(result)
    }

    fun json(player: LocalPlayer): JsonObject {
        val t = trip ?: return obj("active" to false, "state" to "none")
        return obj(
            "active" to active, "state" to t.state, "target" to obj("x" to t.goal.x, "y" to t.goal.y, "z" to t.goal.z),
            "distance" to feet(player).distance(t.goal), "stepsLeft" to t.steps.size - t.index,
            "move" to t.steps.getOrNull(t.index)?.move?.name?.lowercase()?.takeIf { active }, "replans" to t.replans,
            "moves" to t.steps.groupingBy { it.move.name.lowercase() }.eachCount(),
        )
    }

    /** The cell the player stands in; on slabs, farmland and paths the feet are a little inside the ground's cell. */
    fun feet(p: LocalPlayer): Cell = BlockPos.containing(p.x, p.y + 0.4, p.z).cell()

    // ponytail: planned on the render thread, at most one short stutter per 40,000 cells. Move to a worker if it shows.
    private fun plan(p: LocalPlayer, t: Trip) {
        val from = feet(p)
        val distance = from.distance(t.goal)
        if (distance <= maxOf(0.75, t.reach)) return end("reached")
        // A partial path that did not bring us closer will not do so the next time.
        val steps = NavPlanner(t.options.copy(pillarBlocks = NavView.pillarBlocks(p)), NavView(p)).findPath(from, t.goal, t.reach, partial = distance < t.closest - 1)
        t.closest = minOf(t.closest, distance)
        if (steps.isNullOrEmpty()) return end("no_path")
        t.steps = steps
        t.index = 0
        beginStep(t)
    }

    private fun beginStep(t: Trip) {
        t.stepTicks = 0
        t.doorUsed = false
    }

    private fun replan(p: LocalPlayer, t: Trip) {
        if (++t.replans > MAX_REPLANS) return end("stuck")
        t.closest = Double.MAX_VALUE
        plan(p, t)
    }

    fun tick(mc: Minecraft, p: LocalPlayer) {
        val t = trip?.takeIf { it.state == "walking" } ?: return
        if (t.ticksLeft-- <= 0) return end("timeout")
        if (Bot.miningAt != null) return
        val step = t.steps.getOrNull(t.index) ?: return if (p.onGround() || p.isInWater || p.onClimbable()) plan(p, t) else Unit
        if (arrived(p, step)) {
            t.index++
            beginStep(t)
            return
        }
        // The path may be older than the lava that now crosses it.
        val ahead = NavPlanner(t.options, NavView(p))
        if (++t.stepTicks > STEP_TICKS || t.steps.asSequence().drop(t.index).take(LOOK_AHEAD).any { !ahead.holds(it) }) {
            return if (p.onGround() || p.isInWater || p.onClimbable()) replan(p, t) else Unit
        }
        val closed = step.dig.map { it.block() }.firstOrNull { !p.level().getBlockState(it).getCollisionShape(p.level(), it).isEmpty }
        when {
            closed != null -> dig(p, t, closed)
            step.move == Move.PILLAR -> pillar(mc, p, step.pos)
            else -> walk(mc, p, t, step)
        }
    }

    private fun arrived(p: LocalPlayer, step: Step): Boolean {
        val dy = p.y - step.pos.y
        val settled = p.onGround() || p.isInWater || p.onClimbable()
        return hypot(p.x - step.pos.x - 0.5, p.z - step.pos.z - 0.5) < 0.35 && dy > -0.55 && dy < 0.6 && (settled || step.move == Move.WALK)
    }

    private fun dig(p: LocalPlayer, t: Trip, pos: BlockPos) {
        if (!p.onGround() && !p.onClimbable()) return
        t.stepTicks = 0
        Bot.selectTool(p, p.level().getBlockState(pos))
        try {
            Bot.startMining(p, pos, 600)
        } catch (_: ToolError) {
            replan(p, t) // out of reach after a push, or changed meanwhile
        }
    }

    private fun walk(mc: Minecraft, p: LocalPlayer, t: Trip, step: Step) {
        val door = listOf(step.pos.block(), step.pos.up().block()).find { p.level().getBlockState(it).propertyMap()["open"] == "false" }
        if (door != null && !t.doorUsed) {
            t.doorUsed = true
            click(mc, p, BlockHitResult(Vec3.atCenterOf(door), Direction.UP, door, false))
        }
        val dx = step.pos.x + 0.5 - p.x
        val dz = step.pos.z + 0.5 - p.z
        val far = hypot(dx, dz)
        if (far > 0.1) Bot.look(p, Math.toDegrees(Math.atan2(-dx, dz)).toFloat(), 0f)
        val climbing = p.onClimbable() || p.isInWater
        // Straight down a ladder or a shaft: hands off.
        if (far > 0.2 || !climbing && abs(step.pos.y - p.y) < 0.6) Bot.hold(mc.options.keyUp, 1)
        if (t.sprint && step.move == Move.WALK && far > 0.8) Bot.hold(mc.options.keySprint, 1)
        val rises = step.pos.y > p.y + 0.6
        if (rises && (climbing || p.onGround() && far < 1.45) || p.isInWater && step.pos.y > p.y - 0.4) Bot.hold(mc.options.keyJump, 1)
    }

    /** Jumps and puts a block under the feet at the top of the jump. */
    private fun pillar(mc: Minecraft, p: LocalPlayer, to: Cell) {
        val slot = (0..8).find { NavView.canPillarWith(p.inventory.getItem(it)) } ?: return end("no_blocks")
        p.inventory.selectedSlot = slot
        Bot.look(p, p.yRot, 90f)
        val under = to.down().block()
        if (p.onGround()) {
            Bot.hold(mc.options.keyJump, 1)
        } else if (p.y >= to.y && p.level().getBlockState(under).canBeReplaced()) {
            click(mc, p, BlockHitResult(Vec3.atCenterOf(under.below()).add(0.0, 0.5, 0.0), Direction.UP, under.below(), false))
        }
    }

    private fun click(mc: Minecraft, p: LocalPlayer, hit: BlockHitResult) {
        if (mc.gameMode!!.useItemOn(p, InteractionHand.MAIN_HAND, hit).consumesAction()) p.swingUse()
    }
}
