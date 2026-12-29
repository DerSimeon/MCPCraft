package dev.mcpcraft.mod.client

import dev.mcpcraft.core.fail
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.compat.swingAttack
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.concurrent.CompletableFuture

/** The player's body: held keys, view and the block being mined. Render thread only. */
object Bot {
    private class Mining(val pos: BlockPos, val before: BlockState, var ticksLeft: Int, val done: CompletableFuture<String>)

    private val held = mutableMapOf<KeyMapping, Int>()
    private var mining: Mining? = null
    private var lastSequence = 0
    var sequence: InputSequence? = null; private set

    val miningAt: BlockPos? get() = mining?.pos
    val busy: Boolean get() = Navigator.active || held.isNotEmpty() || mining != null || sequence?.state == "running"

    /** Holds [key] for [ticks] game ticks. */
    fun hold(key: KeyMapping, ticks: Int) {
        held[key] = ticks
        key.isDown = true
    }

    fun release(key: KeyMapping) {
        if (held.remove(key) != null) key.isDown = false
    }

    fun release() {
        held.keys.forEach { it.isDown = false }
        held.clear()
        sequence?.end("stopped")
        Navigator.end("stopped")
        endMining("cancelled")
    }

    fun startSequence(steps: List<InputSequence.Step>, ticks: Int): InputSequence {
        release()
        return InputSequence(++lastSequence, steps, ticks).also { sequence = it }
    }

    fun tick(mc: Minecraft) {
        val player = mc.player
        if (player == null || !player.isAlive) {
            if (busy) release()
            return
        }
        Navigator.tick(mc, player)
        val iterator = held.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.setValue(entry.value - 1)
            if (entry.value < 0) {
                entry.key.isDown = false
                iterator.remove()
            } else {
                entry.key.isDown = true // opening a screen lets go of all keys
            }
        }
        sequence?.tick()
        mining?.let { mine(mc, player, it) }
    }

    /** Selects the hotbar slot that digs [state] fastest. */
    fun selectTool(player: LocalPlayer, state: BlockState) {
        val inventory = player.inventory
        inventory.selectedSlot = (0..8).sortedBy { if (it == inventory.selectedSlot) 0 else 1 }.maxBy { slot ->
            val stack = inventory.getItem(slot)
            (if (!state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state)) 1_000f else 0f) + stack.getDestroySpeed(state)
        }
    }

    fun look(player: LocalPlayer, yaw: Float, pitch: Float) {
        player.yRot = Mth.wrapDegrees(yaw)
        player.xRot = pitch.coerceIn(-90f, 90f)
        player.yHeadRot = player.yRot
    }

    fun lookAt(player: LocalPlayer, target: Vec3) {
        val d = target.subtract(player.eyePosition)
        look(player, Math.toDegrees(Math.atan2(-d.x, d.z)).toFloat(), Math.toDegrees(-Math.atan2(d.y, d.horizontalDistance())).toFloat())
    }

    /** Starts digging; the future gives "broken", "out_of_reach", "timeout" or "cancelled". */
    fun startMining(player: LocalPlayer, pos: BlockPos, ticks: Int): CompletableFuture<String> {
        val state = player.level().getBlockState(pos)
        if (state.isAir) fail("nothing_there", "There is no block at ${pos.toShortString()}.")
        if (!player.isWithinBlockInteractionRange(pos, 0.0)) fail("out_of_reach", "The block at ${pos.toShortString()} is out of reach.")
        if (state.getDestroySpeed(player.level(), pos) < 0 && !player.abilities.instabuild) fail("unbreakable", "${state.id} cannot be broken.")
        endMining("cancelled")
        return CompletableFuture<String>().also { mining = Mining(pos.immutable(), state, ticks, it) }
    }

    private fun mine(mc: Minecraft, player: LocalPlayer, m: Mining) {
        val state = player.level().getBlockState(m.pos)
        when {
            state.block != m.before.block -> return endMining("broken")
            !player.isWithinBlockInteractionRange(m.pos, 0.0) -> return endMining("out_of_reach")
            m.ticksLeft-- <= 0 -> return endMining("timeout")
        }
        lookAt(player, Vec3.atCenterOf(m.pos))
        val eye = player.eyePosition.subtract(Vec3.atCenterOf(m.pos))
        if (mc.gameMode!!.continueDestroyBlock(m.pos, Direction.getApproximateNearest(eye))) player.swingAttack()
    }

    private fun endMining(result: String) {
        val m = mining ?: return
        mining = null
        if (result != "broken") Minecraft.getInstance().gameMode?.stopDestroyBlock()
        McpCraft.events.emit("mining_finished", "pos" to m.pos.json(), "block" to m.before.id, "result" to result)
        m.done.complete(result)
    }
}
