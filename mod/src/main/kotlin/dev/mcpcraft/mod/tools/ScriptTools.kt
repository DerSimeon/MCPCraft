package dev.mcpcraft.mod.tools

import dev.mcpcraft.core.Args
import dev.mcpcraft.core.Effect.OVERWRITE
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.WRITE
import dev.mcpcraft.core.Params
import dev.mcpcraft.core.ScriptEngine
import dev.mcpcraft.core.Skill
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.mod.McpCraft

private const val SKILL_NAME = "^[a-z][a-z0-9_]{0,47}$"

/** Memory of the world being played; a dedicated server has one of its own. */
fun currentMemory() = McpCraft.memory.world(
    McpCraft.client?.let { it.worldId ?: fail("not_in_world", "The player is not in a world.") } ?: "server",
)

fun registerScriptTools(tools: ToolRegistry) = tools.group("scripts") {
    fun Params.runOptions() {
        param("args", obj(), "Any JSON value; the program reads it as mc.args.", optional = true)
        number("timeoutSeconds", 1.0..300.0, default = 60.0)
    }

    tool(
        "run_script", WRITE,
        "Runs a JavaScript program that drives the game, instead of many tool calls. Every tool is a function with the same arguments: const me = mc.get_self(); mc.look_at({x, y, z}); mc.call(\"get_block\", {x, y, z}). " +
            "Calls are synchronous: no async, await or promises, and no classes or spread in calls; other modern syntax works. mc.sleep(ms) waits, mc.log(...) records, mc.args holds args, return gives the result. A failed call throws an Error with a code. " +
            "Limits: ${ScriptEngine.MAX_CALLS} calls, 300 seconds. No files, network or Java. Not available: supervised_* and script tools. Movement is released when a script fails. Keep programs that work with save_skill.",
        { string("code", "The body of a function.", max = 100_000); runOptions() }, openWorld = true, untrusted = true,
    ) { a -> run(a, a.str("code")).text }

    tool("save_skill", OVERWRITE, "Keeps a program for this world under a name, to run again with run_skill. An existing one is replaced. The code must compile.", {
        string("name", pattern = SKILL_NAME); string("description", "What it does and which args it takes.", max = 300); string("code", max = 100_000)
    }) { a ->
        McpCraft.scripts.check(a.str("code"))?.let { fail("syntax_error", it) }
        val created = currentMemory().saveSkill(Skill(a.str("name"), a.str("description"), a.str("code")))
        "${if (created) "Saved" else "Replaced"} skill ${a.str("name")}."
    }

    tool("list_skills", READ, "The saved programs of this world. With name, that one's code.", { string("name", optional = true) }) { a ->
        val name = a.strOrNull("name")
        if (name != null) currentMemory().skill(name).let { "${line(it)}\n---\n${it.code}" }
        else currentMemory().skills().joinToString("\n", transform = ::line).ifEmpty { "No skills yet." }
    }

    tool("run_skill", WRITE, "Runs a saved program with args, like run_script.", { string("name"); runOptions() }, openWorld = true, untrusted = true) { a ->
        val memory = currentMemory()
        val result = run(a, memory.skill(a.str("name")).code)
        memory.recordRun(a.str("name"), result.ok)
        result.text
    }

    tool("delete_skill", OVERWRITE, "Deletes a saved program.", { string("name") }) { a ->
        if (currentMemory().deleteSkill(a.str("name"))) "Deleted." else notFound("No skill named ${a.str("name")}.")
    }
}

private fun obj() = com.google.gson.JsonObject()

private fun line(s: Skill) = "${s.name}: ${s.description} (${if (s.lastOk == null) "never run" else "${s.runs} runs, the last one ${if (s.lastOk == true) "worked" else "failed"}"})"

private fun run(a: Args, code: String): ScriptEngine.Run = McpCraft.jobs.holdBody {
    McpCraft.scripts.run(code, a.json["args"], a.num("timeoutSeconds")).also { if (!it.ok && it.calls > 0) McpCraft.client?.release() }
}
