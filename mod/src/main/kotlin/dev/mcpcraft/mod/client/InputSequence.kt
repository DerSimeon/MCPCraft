package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.obj
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft

/** Presses keys for exact numbers of client ticks. Render thread only. */
class InputSequence(private val id: Int, private val steps: List<Step>, private var ticksLeft: Int) {
    /** Sets [key] up or down, or waits when it is null. */
    class Step(val name: String, val key: KeyMapping?, val down: Boolean, val waitTicks: Int)

    private val transitions = mutableListOf<JsonObject>()
    private val held = mutableSetOf<KeyMapping>()
    private var next = 0
    private var waiting = 0
    private var tick = 0
    var state = "running"; private set

    fun tick() {
        if (state != "running") return
        tick++
        if (ticksLeft-- <= 0) return end("timeout")
        held.forEach { it.isDown = true }
        if (waiting > 0 && --waiting > 0) return
        while (next < steps.size) {
            val step = steps[next++]
            if (step.key == null) {
                waiting = step.waitTicks
                return
            }
            // A click counter makes attack and use act; isDown alone only keeps them going.
            if (step.down && held.add(step.key)) KeyMapping.click(keyOf(step.key))
            if (!step.down) held.remove(step.key)
            step.key.isDown = step.down
            transitions += obj("tick" to tick, "input" to step.name, "down" to step.down)
        }
        end("done")
    }

    fun end(reason: String) {
        if (state != "running") return
        held.forEach { it.isDown = false }
        held.clear()
        state = reason
    }

    fun json() = obj("id" to id, "state" to state, "ticks" to tick, "transitions" to transitions.toList())

    private fun keyOf(key: KeyMapping) = com.mojang.blaze3d.platform.InputConstants.getKey(key.saveString())

    companion object {
        fun key(mc: Minecraft, name: String): KeyMapping = with(mc.options) {
            when (name) {
                "forward" -> keyUp
                "back" -> keyDown
                "left" -> keyLeft
                "right" -> keyRight
                "jump" -> keyJump
                "sneak" -> keyShift
                "sprint" -> keySprint
                "use" -> keyUse
                else -> keyAttack
            }
        }
    }
}
