package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.gson
import dev.mcpcraft.core.obj
import dev.mcpcraft.core.string
import dev.mcpcraft.mod.compat.addLocal
import dev.mcpcraft.mod.compat.chat
import net.minecraft.network.chat.Component

fun registerRecordingTools(tools: ToolRegistry) = tools.group("recording") {
    tool("start_recording", STEER, "Records what the player does by hand: where they walk, hotbar choices, blocks broken, blocks, items and entities used, and chat. They are told so in chat. Ask them to show a task, then call stop_recording.") {
        if (Recorder.recording) fail("busy", "A recording is running already.")
        ClientGame.withPlayer { mc, _ ->
            Recorder.start()
            mc.chat.addLocal(Component.literal("[MCPCraft] The AI is recording what you do."))
        }
        obj("recording" to true)
    }
    tool("recording_status", READ, "Whether a recording runs and how many steps it has.") { obj("recording" to Recorder.recording, "steps" to Recorder.count) }
    tool("stop_recording", STEER, "Ends the recording and returns its steps, and draft: a run_script program that repeats them and can serve as a test.", untrusted = true) {
        val steps = Recorder.stop()
        ClientGame.withPlayer { mc, _ -> mc.chat.addLocal(Component.literal("[MCPCraft] Recording ended.")) }
        obj("steps" to steps, "draft" to draft(steps))
    }
}

/** Turns steps into a script that walks to each one and repeats it. */
private fun draft(steps: List<JsonObject>): String = buildList {
    add("// Draft from a recording. Entities are found again by type.")
    add("function go(p) { mc.navigate_to({x: p.x, y: p.y, z: p.z, reachRadius: 1}); while (mc.navigation_status().active) mc.sleep(200); }")
    add("function near(type) { const e = mc.query_entities({types: [type], radius: 6}).entities[0]; if (!e) throw new Error('no ' + type + ' here'); return e.uuid; }")
    for (s in steps) {
        val p = gson.toJson(s["pos"])
        val type = gson.toJson(s["type"])
        add(
            when (s.string("kind")) {
                "move" -> "go($p);"
                "select" -> "mc.select_hotbar_slot({slot: ${s["slot"]}});"
                "break_block" -> "mc.break_block($p);"
                "use_on_block" -> "mc.place_block({...$p, face: ${gson.toJson(s["face"])}});"
                "use_item" -> "mc.use_item();"
                "attack" -> "mc.attack_entity({uuid: near($type)});"
                "use_entity" -> "mc.use_entity({uuid: near($type)});"
                "chat" -> "mc.send_chat({message: ${gson.toJson(s["message"])}});"
                else -> "// ${s.string("kind")}"
            },
        )
    }
}.joinToString("\n")
