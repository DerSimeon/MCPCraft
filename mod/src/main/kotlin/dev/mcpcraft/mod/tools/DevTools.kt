package dev.mcpcraft.mod.tools

import com.google.gson.JsonObject
import dev.mcpcraft.core.Effect.OVERWRITE
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.fullId
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.ServerHooks
import dev.mcpcraft.mod.block
import dev.mcpcraft.mod.compat.stopTickSprint
import dev.mcpcraft.mod.entity
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.level
import dev.mcpcraft.mod.onServer
import dev.mcpcraft.mod.spec
import dev.mcpcraft.mod.typeId
import dev.mcpcraft.mod.uuid
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.goal.GoalSelector
import net.minecraft.world.entity.ai.memory.MemoryModuleType
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val MAX_WATCH_VOLUME = 32 * 32 * 32
private const val WATCH_SECONDS = 10L

fun registerDevTools(tools: ToolRegistry) = tools.group("devtools") {
    tool("list_mods", READ, "The loaded mods: id, name and version.", untrusted = true) {
        obj("loader" to McpCraft.loader.name, "loaderVersion" to McpCraft.loader.version, "mods" to McpCraft.loader.mods().sortedBy { it.id }.map { obj("id" to it.id, "name" to it.name, "version" to it.version) })
    }

    tool("list_registry", READ, "Without registry: the built-in registries and their sizes. With one (item, block, entity_type and so on): its ids, filtered by namespace (a mod id) and text.", {
        string("registry", max = 128, optional = true); string("namespace", max = 64, optional = true); string("contains", max = 128, optional = true); int("limit", 1..5000, default = 500)
    }) { a ->
        val name = a.strOrNull("registry") ?: return@tool obj("registries" to BuiltInRegistries.REGISTRY.keySet().map { it.toString() }.sorted().map { id -> obj("id" to id, "size" to registry(id)!!.size()) })
        val registry = registry(fullId(name)) ?: notFound("No built-in registry $name. Call list_registry without arguments for the list.")
        val ids = registry.keySet().filter { a.strOrNull("namespace") in setOf(null, it.namespace) }.map { it.toString() }.filter { a.strOrNull("contains").orEmpty() in it }.sorted()
        obj("registry" to fullId(name), "total" to ids.size, "ids" to ids.take(a.int("limit")))
    }

    tool("read_log", READ, "The newest entries of the game log, each with its stack trace. level keeps that level and worse. Addresses and the home folder are replaced.", {
        choice("file", "latest", "debug", default = "latest"); choice("level", "TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL", optional = true)
        string("contains", max = 256, optional = true); int("lines", 1..1000, "How many entries.", default = 100)
    }, untrusted = true) { a -> McpCraft.logs.read(a.str("file"), a.strOrNull("level"), a.strOrNull("contains"), a.int("lines")).joinToString("\n").ifEmpty { "No matching entries." } }

    tool("read_crash_report", READ, "A crash report of this game folder: index 0 is the newest.", { int("index", 0..1000, default = 0); int("maxChars", 1_000..200_000, default = 20_000) }, untrusted = true) { a ->
        val (names, text) = McpCraft.logs.crashReport(a.int("index"), a.int("maxChars"))
        if (names.isEmpty()) "There are no crash reports." else "newest: ${names.joinToString()}\n\n${text ?: "There is no report number ${a.int("index")}."}"
    }

    tool("tick_control", OVERWRITE, "Reads or changes how the game ticks, like /tick, for everybody on the server: query, freeze, unfreeze, step (ticks, while frozen), sprint (ticks, as fast as possible), stop_sprint, rate (ticks per second, normally 20). Changing it also needs enableCommands.", {
        choice("action", "query", "freeze", "unfreeze", "step", "sprint", "stop_sprint", "rate", default = "query")
        int("ticks", 1..72_000, "For step and sprint.", optional = true); number("rate", 1.0..10_000.0, "For rate.", optional = true)
    }) { a ->
        val action = a.str("action")
        if (action != "query") McpCraft.config.requireGroup("command")
        fun ticks() = a.intOrNull("ticks") ?: badRequest("$action needs ticks.")
        onServer { s ->
            val m = s.tickRateManager()
            when (action) {
                "freeze" -> m.setFrozen(true)
                "unfreeze" -> m.setFrozen(false)
                "step" -> if (!m.stepGameIfPaused(ticks())) fail("not_frozen", "Freeze the game first.")
                "sprint" -> m.requestGameToSprint(ticks())
                "stop_sprint" -> s.stopTickSprint()
                "rate" -> m.setTickRate((a.numOrNull("rate") ?: badRequest("rate needs rate.")).toFloat())
            }
            obj("rate" to m.tickrate(), "frozen" to m.isFrozen, "sprinting" to m.isSprinting)
        }
    }

    tool("watch_blocks", READ, "Watches a region (up to 32x32x32) for a number of server ticks and lists every block change with its tick: shows what redstone, farms and machines really do. Ends after 10 seconds at the latest. Changes undone within one tick are not seen.", {
        vec("from"); vec("to"); dimension(); int("ticks", 1..200, default = 40); int("maxChanges", 1..1000, default = 200)
    }) { a ->
        val from = a.block("from"); val to = a.block("to")
        val volume = (1L + kotlin.math.abs(from.x - to.x)) * (1L + kotlin.math.abs(from.y - to.y)) * (1L + kotlin.math.abs(from.z - to.z))
        if (volume > MAX_WATCH_VOLUME) badRequest("The region has $volume positions; the limit is $MAX_WATCH_VOLUME.")
        val changes = java.util.Collections.synchronizedList(mutableListOf<JsonObject>())
        val done = CountDownLatch(1)
        var tick = 0
        onServer { s ->
            val level = s.level(a.strOrNull("dimension"))
            val cells = BlockPos.betweenClosed(from, to).map { it.immutable() }
            fun sample(): Array<BlockState?> = Array(cells.size) { i -> cells[i].let { if (level.isLoaded(it)) level.getBlockState(it) else null } }
            var before = sample()
            ServerHooks.tickers += { _ ->
                tick++
                val now = sample()
                for (i in cells.indices) {
                    val old = before[i]; val new = now[i]
                    if (old !== new && old != null && new != null && changes.size < a.int("maxChanges")) changes += obj("tick" to tick, "pos" to cells[i].json(), "before" to old.spec.toString(), "after" to new.spec.toString())
                }
                before = now
                (tick < a.int("ticks") && changes.size < a.int("maxChanges") && done.count > 0).also { if (!it) done.countDown() }
            }
        }
        done.await(WATCH_SECONDS, TimeUnit.SECONDS)
        done.countDown() // stops the ticker when the time ran out
        obj("ticks" to tick, "truncated" to (changes.size >= a.int("maxChanges")), "changes" to changes.toList())
    }

    tool("inspect_mob_brain", READ, "What a mob is thinking: target, path, goals by priority, and for brain-driven mobs their activities, behaviors and memories.", { string("uuid", "From query_entities.") }, untrusted = true) { a ->
        onServer { s ->
            val e = s.entity(uuid(a.str("uuid"))) as? LivingEntity ?: badRequest("That is not a living entity.")
            val mob = e as? Mob
            val selectors = if (mob == null) emptyList() else goalSelectors(mob)
            val brain = e.brain
            obj(
                "type" to e.typeId, "name" to e.name.string, "pos" to e.position().json(), "dimension" to e.level().id,
                "target" to mob?.target?.json(), "walkingTo" to mob?.navigation?.takeIf { !it.isDone }?.targetPos?.json(),
                "goals" to selectors.getOrNull(0)?.let(::goals), "targetGoals" to selectors.getOrNull(1)?.let(::goals),
                "activities" to brain.activeActivities.map { it.name },
                "behaviors" to brain.runningBehaviors.map { it.debugString() },
                "memories" to BuiltInRegistries.MEMORY_MODULE_TYPE.mapNotNull { type -> memory(e, type)?.let { BuiltInRegistries.MEMORY_MODULE_TYPE.getKey(type).toString() to it } }.toMap(),
            )
        }
    }
}

private fun registry(id: String) = net.minecraft.resources.Identifier.tryParse(id)?.let { BuiltInRegistries.REGISTRY.getValue(it) }

/** goalSelector and targetSelector are not public everywhere, so they are found by type, in declaration order. */
private fun goalSelectors(mob: Mob): List<GoalSelector> = Mob::class.java.declaredFields
    .filter { it.type == GoalSelector::class.java }.map { it.isAccessible = true; it.get(mob) as GoalSelector }

private fun goals(selector: GoalSelector) = selector.availableGoals.sortedBy { it.priority }
    .map { obj("goal" to it.goal.javaClass.name.substringAfterLast('.'), "priority" to it.priority, "running" to it.isRunning) }

private fun memory(e: LivingEntity, type: MemoryModuleType<*>): String? {
    val value = try {
        if (e.brain.hasMemoryValue(type)) e.brain.getMemory(type).orElse(null) else null
    } catch (_: IllegalStateException) {
        null // not registered in this brain
    } ?: return null
    return (if (value is Entity) "${value.typeId} ${value.uuid}" else value.toString()).take(200)
}
