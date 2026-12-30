package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.Params
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.compat.swingUse
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.vec
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.Vec3

private val MOVES = arrayOf("forward", "back", "left", "right", "jump", "sneak", "sprint")
private const val FOREVER = Int.MAX_VALUE

fun registerControlTools(tools: ToolRegistry) = tools.group("control") {
    tool("set_movement", STEER, "Holds or lets go of movement keys. They stay that way until changed; those left out keep their state. Use look to steer and stop_movement to stop.", {
        MOVES.forEach { bool(it, optional = true) }
    }) { a ->
        ClientGame.act { mc, _ ->
            for (name in MOVES) {
                val down = a.boolOrNull(name) ?: continue
                InputSequence.key(mc, name).let { if (down) Bot.hold(it, FOREVER) else Bot.release(it) }
            }
            obj("held" to MOVES.filter { InputSequence.key(mc, it).isDown })
        }
    }

    // Stopping must work even while the AI is paused or a job runs.
    tool("stop_movement", STEER, "Lets go of all keys and stops mining and input sequences.") {
        ClientGame.withPlayer { _, _ -> Bot.release() }
        obj("stopped" to true)
    }

    tool("look", STEER, "Turns the view: absolute yaw (0 south, 90 west, 180 north, -90 east) and pitch (-90 up, 90 down), or changes by deltaYaw and deltaPitch.", {
        number("yaw", optional = true); number("pitch", -90.0..90.0, optional = true); number("deltaYaw", optional = true); number("deltaPitch", optional = true)
    }) { a ->
        ClientGame.act { _, p ->
            val yaw = ((a.numOrNull("yaw") ?: p.yRot.toDouble()) + (a.numOrNull("deltaYaw") ?: 0.0)).toFloat()
            val pitch = ((a.numOrNull("pitch") ?: p.xRot.toDouble()) + (a.numOrNull("deltaPitch") ?: 0.0)).toFloat().coerceIn(-90f, 90f)
            Sight.requireNoAim(p, Vec3.directionFromRotation(pitch, yaw))
            Bot.look(p, yaw, pitch)
            obj("yaw" to p.yRot, "pitch" to p.xRot)
        }
    }

    tool("look_at", STEER, "Turns to face a point.", { position() }) { a ->
        ClientGame.act { _, p ->
            Sight.requireNoAim(p, a.vec().subtract(p.eyePosition))
            Bot.lookAt(p, a.vec())
            obj("yaw" to p.yRot, "pitch" to p.xRot)
        }
    }

    tool("jump", STEER, "Jumps once.") {
        ClientGame.act { mc, _ -> Bot.hold(mc.options.keyJump, 2) }
        obj("jumped" to true)
    }

    tool("start_using_item", STEER, "Holds the use key with the held item: eat, drink, draw a bow, raise a shield. Goes on until stop_using_item.") {
        ClientGame.act { mc, p ->
            Sight.requireNoRangedWeapon(p)
            Bot.hold(mc.options.keyUse, FOREVER)
            if (mc.gameMode!!.useItem(p, InteractionHand.MAIN_HAND).consumesAction() && !p.isUsingItem) p.swingUse()
        }
        val using = waitFor(1_000) { ClientGame.withPlayer { _, p -> p.isUsingItem } }
        if (!using) ClientGame.withPlayer { mc, _ -> Bot.release(mc.options.keyUse) }
        ClientGame.withPlayer { _, p -> obj("using" to using, "item" to p.mainHandItem.id, "note" to if (using) null else "The item has no hold action or its use was refused.") }
    }

    tool("stop_using_item", STEER, "Lets go of the use key: a drawn bow shoots, eating stops.") {
        ClientGame.withPlayer { mc, p ->
            val was = p.isUsingItem
            Bot.release(mc.options.keyUse)
            if (was) mc.gameMode!!.releaseUsingItem(p)
            obj("wasUsing" to was)
        }
    }

    tool("run_sequence", STEER, "Presses keys with exact timing in client ticks (20 per second). Each step is {input, down}, {input, tap: true} (down for two ticks) or {waitTicks}. Everything is let go at the end. Follow it with sequence_status.", {
        val step = Params().apply {
            choice("input", *MOVES, "use", "attack", optional = true)
            bool("down", optional = true); bool("tap", optional = true); int("waitTicks", 1..1200, optional = true)
        }
        list("steps", step.schema(), size = 1..64)
        int("timeoutTicks", 1..2400, default = 200)
    }) { a ->
        ClientGame.act { mc, _ ->
            val steps = a.children("steps").flatMap { s ->
                val wait = s.intOrNull("waitTicks")
                val input = s.strOrNull("input")
                if ((wait == null) == (input == null)) badRequest("Each step has either input or waitTicks.")
                // These keys hit whatever is in front, players too.
                if (input in setOf("attack", "use") && !Sight.pvp) Sight.noPvp("The $input key (use break_block, use_item or attack_entity instead)")
                if (input == null) return@flatMap listOf(InputSequence.Step("wait", null, false, wait!!))
                val key = InputSequence.key(mc, input)
                fun press(down: Boolean) = InputSequence.Step(input, key, down, 0)
                if (s.boolOrNull("tap") == true) listOf(press(true), InputSequence.Step("wait", null, false, 2), press(false))
                else listOf(press(s.boolOrNull("down") ?: badRequest("$input needs down or tap.")))
            }
            Bot.startSequence(steps, a.int("timeoutTicks")).json()
        }
    }

    tool("sequence_status", READ, "The running or last input sequence with the key changes it made.") {
        ClientGame.withPlayer { _, _ -> Bot.sequence?.json() ?: obj("state" to "none") }
    }
}

/** Polls [condition] off the render thread until it holds or [ms] passed. */
fun waitFor(ms: Long, condition: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + ms
    while (!condition()) {
        if (System.currentTimeMillis() > end) return false
        Thread.sleep(50)
    }
    return true
}
