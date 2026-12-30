package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Args
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.WRITE
import dev.mcpcraft.core.Goal
import dev.mcpcraft.core.Memory
import dev.mcpcraft.core.Place
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fullId
import dev.mcpcraft.core.group
import dev.mcpcraft.core.itemsText
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.planCraft
import dev.mcpcraft.core.relativeTo
import dev.mcpcraft.core.shortId
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.tools.currentMemory
import dev.mcpcraft.mod.typeId
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.monster.Enemy

private val KINDS = arrayOf("note", "place", "container", "player", "lesson", "plan")

fun LocalPlayer.here() = Place(level().id, x, y, z)
fun LocalPlayer.items(): Map<String, Int> = (0..40).map(inventory::getItem).filter { !it.isEmpty }.groupingBy { it.id }.fold(0) { n, s -> n + s.count }

private fun line(m: Memory, distance: Double?) = "#${m.id} [${m.kind}] ${m.title}" +
    (m.pos?.let { " @ ${it.text()} ${shortId(it.dim)}" } ?: "") + (distance?.let { " (${it.toInt()} m)" } ?: "") +
    (if (m.tags.isNotEmpty()) " {${m.tags.joinToString()}}" else "") + (if (m.status != "valid") " <${m.status}>" else "") +
    (m.items?.let { " holds ${itemsText(it, 12).ifEmpty { "nothing" }}" } ?: "") + if (m.body.isNotEmpty()) ": ${m.body}" else ""

/** Scans and keeps what was seen. Returns the scan and a summary. */
fun observe(radius: Int, find: List<String> = emptyList()): Pair<Scan, String> {
    val memory = currentMemory()
    val (scan, at) = ClientGame.withPlayer { _, p -> Scan.around(p, radius, find.map(::fullId).toSet()) to p.here() }
    val fresh = memory.observeChunks(at.dim, scan.chunks)
    // Out of sight is not gone.
    val inSight = ClientGame.withPlayer { _, _ -> memory.memories().mapNotNull { it.pos }.filter { it.dim == at.dim && scan.covers(it) && Sight.sees(BlockPos.containing(it.x, it.y, it.z)) }.toSet() }
    val (added, gone) = memory.observePlaces(scan.places, inSight::contains)
    val ores = scan.chunks.flatMap { it.counts.entries }.groupingBy { it.key }.fold(0) { n, e -> n + e.value }
    return scan to listOfNotNull(
        "mapped ${scan.chunks.size} chunks ($fresh new) around ${at.text()} ${shortId(at.dim)}",
        "biomes: ${scan.chunks.groupingBy { shortId(it.biome) }.eachCount().entries.sortedByDescending { it.value }.take(5).joinToString { "${it.key} ${it.value}" }}",
        if (ores.isNotEmpty()) "blocks: ${itemsText(ores, 20)}" else null,
        if (added.isNotEmpty()) "new places: ${added.take(15).joinToString("; ")}${if (added.size > 15) "; +${added.size - 15} more" else ""}" else null,
        if (gone.isNotEmpty()) "gone: ${gone.take(15).joinToString("; ")}" else null,
    ).joinToString("\n")
}

fun registerMemoryTools(tools: ToolRegistry) = tools.group("agent") {
    tool("agent_brief", READ, "Where things stand: position, health, inventory, next goal, running job, nearby memories. Start every session with it.", untrusted = true) {
        val memory = currentMemory()
        val (at, text) = ClientGame.withPlayer { mc, p ->
            p.here() to "you: ${p.here().text()} ${shortId(p.level().id)}, health ${p.health.toInt()}/${p.maxHealth.toInt()}, food ${p.foodData.foodLevel}, ${mc.gameMode?.playerMode?.getName()}\ninventory: ${itemsText(p.items(), 20).ifEmpty { "empty" }}"
        }
        listOfNotNull(
            "world ${ClientGame.worldId}: ${memory.memories().size} memories, ${memory.chunkCount} chunks mapped, ${memory.skills().size} skills", text,
            McpCraft.jobs.running?.text(), "next goal: ${memory.nextGoal()?.let { "#${it.id} ${it.title}${if (it.doneWhen.isEmpty()) "" else " (done when: ${it.doneWhen})"}" } ?: "none; add one with goal_add"}",
            memory.recall(near = at, limit = 6).joinToString("\n") { (m, d) -> line(m, d) }.ifEmpty { null }?.let { "nearby and important:\n$it" },
        ).joinToString("\n")
    }

    tool("observe", WRITE, "Scans the loaded chunks and adds them to the map and memory: terrain, ore and log counts, storage and workstations. find lists the nearest blocks of those ids too.", {
        int("radius", 1..12, "In chunks.", default = 6); strings("find", "E.g. [\"iron_ore\"].", optional = true)
    }) { a ->
        val (scan, text) = observe(a.int("radius"), a.strings("find"))
        val yaw = ClientGame.withPlayer { _, p -> p.position() to p.yRot.toDouble() }
        text + if (a.has("find")) "\nfound:\n" + scan.found.take(12).joinToString("\n") { "${shortId(it.id)} @ ${it.pos.toShortString()} ${where(it.pos, yaw.first, yaw.second)}${if (it.exposed) "" else ", buried"}" }.ifEmpty { "none loaded" } else ""
    }

    tool("map_view", READ, "The explored map as text, north up, one character per chunk.", { int("radius", 2..24, default = 10) }) { a ->
        val at = ClientGame.withPlayer { _, p -> p.here() }
        val (rows, legend) = currentMemory().map(at, a.int("radius"))
        "${rows.joinToString("\n")}\n$legend"
    }

    tool("surroundings", READ, "What is around you in words: hazards, mobs, dropped items, useful blocks, each with direction and distance.", {
        int("radius", 4..48, default = 16); strings("find", optional = true); int("limit", 1..40, default = 12)
    }, untrusted = true) { a ->
        val radius = a.int("radius")
        ClientGame.withPlayer { _, p ->
            val limit = a.int("limit")
            val yaw = p.yRot.toDouble()
            val entities = p.level().getEntities(p, p.boundingBox.inflate(radius.toDouble())) { it.isAlive && Sight.sees(it) }.sortedBy { it.distanceTo(p) }
            fun section(title: String, lines: List<String>) = if (lines.isEmpty()) null else "$title:\n${lines.take(limit).joinToString("\n") { "  $it" }}"
            val find = a.strings("find").map(::fullId).toSet()
            val scan = Scan.around(p, radius / 16 + 1, find, 400)
            val near = { pos: BlockPos -> pos.closerToCenterThan(p.position(), radius.toDouble()) }
            val lava = BlockPos.betweenClosed(p.blockPosition().offset(-6, -4, -6), p.blockPosition().offset(6, 3, 6)).filter { p.level().getFluidState(it).`is`(net.minecraft.tags.FluidTags.LAVA) && Sight.sees(it) }.map { it.immutable() }.minByOrNull { it.distSqr(p.blockPosition()) }
            listOfNotNull(
                "at ${p.here().text()}, facing ${p.direction.getName()}, light ${p.level().getMaxLocalRawBrightness(p.blockPosition())}",
                lava?.let { "danger: lava ${where(it, p.position(), yaw)}" },
                section("hostile", entities.filter { it is Enemy }.map { "${shortId(it.typeId)} ${relativeTo(yaw, it.x - p.x, it.y - p.y, it.z - p.z)} ${it.uuid}" }),
                section("others", entities.filter { it is LivingEntity && it !is Enemy }.map { "${shortId(it.typeId)} ${it.name.string} ${relativeTo(yaw, it.x - p.x, it.y - p.y, it.z - p.z)} ${it.uuid}" }),
                section("items", entities.filterIsInstance<ItemEntity>().map { "${it.item.count} ${shortId(it.item.id)} ${relativeTo(yaw, it.x - p.x, it.y - p.y, it.z - p.z)}" }),
                section("places", scan.places.map { (at, id) -> BlockPos.containing(at.x, at.y, at.z) to id }.filter { near(it.first) }.sortedBy { it.first.distSqr(p.blockPosition()) }.map { "${shortId(it.second)} ${where(it.first, p.position(), yaw)}" }),
                section("found", scan.found.filter { near(it.pos) }.map { "${shortId(it.id)} ${where(it.pos, p.position(), yaw)}${if (it.exposed) "" else ", buried"}" }),
            ).joinToString("\n")
        }
    }

    tool("remember", WRITE, "Keeps something for this world. Places get your position unless you give one.", {
        choice("kind", *KINDS, default = "note"); string("title", max = 120); string("body", max = 4000, optional = true); strings("tags", "E.g. [\"base\"].", optional = true)
        bool("here", "Attach your position; on for places.", optional = true); position(optional = true); dimension(); number("importance", 0.0..1.0, default = 0.5)
    }) { a ->
        val at = ClientGame.withPlayer { _, p -> p.here() }
        val pos = if (a.has("x") && a.has("z")) Place(a.strOrNull("dimension")?.let(::fullId) ?: at.dim, a.num("x"), a.numOrNull("y") ?: at.y, a.num("z")) else at.takeIf { a.boolOrNull("here") ?: (a.str("kind") == "place") }
        line(currentMemory().remember(Memory(kind = a.str("kind"), title = a.str("title"), body = a.strOrNull("body").orEmpty(), tags = a.strings("tags"), pos = pos, importance = a.num("importance"))), null)
    }

    tool("recall", READ, "Searches memory by words, kind, tags and distance, best first. Without a query, what is near and important.", {
        string("query", optional = true); choice("kind", *KINDS, optional = true); strings("tags", optional = true); number("radius", 1.0..1e6, optional = true)
        int("limit", 1..50, default = 10); list("ids", dev.mcpcraft.core.obj("type" to "integer"), optional = true); bool("includeGone", default = false)
    }, untrusted = true) { a ->
        val memory = currentMemory()
        if (a.has("ids")) return@tool a.json["ids"].asJsonArray.mapNotNull { memory.memory(it.asInt) }.joinToString("\n") { line(it, null) }.ifEmpty { "None of these exist." }
        val at = ClientGame.withPlayer { _, p -> p.here() }
        memory.recall(a.strOrNull("query"), at, a.numOrNull("radius"), a.strOrNull("kind"), a.strings("tags"), a.bool("includeGone"), a.int("limit")).joinToString("\n") { (m, d) -> line(m, d) }.ifEmpty { "Nothing remembered about that." } +
            (a.strOrNull("query")?.let { q -> memory.resources(at, q.lowercase().split(' ').filter { it.length > 2 }).joinToString("\n") { (c, n) -> "mapped: ${itemsText(n)} in the chunk at ${c.x * 16 + 8} ${c.z * 16 + 8}" }.ifEmpty { null }?.let { "\n$it" } } ?: "")
    }

    tool("memory_update", WRITE, "Changes or deletes a memory.", {
        int("id"); string("title", max = 120, optional = true); string("body", max = 4000, optional = true); strings("tags", optional = true)
        number("importance", 0.0..1.0, optional = true); choice("status", "valid", "gone", optional = true); bool("delete", default = false)
    }) { a ->
        val memory = currentMemory()
        if (a.bool("delete")) return@tool if (memory.forget(a.int("id"))) "Forgotten." else notFound("No memory #${a.int("id")}.")
        val m = memory.update(a.int("id")) {
            a.strOrNull("title")?.let { title = it }
            a.strOrNull("body")?.let { body = it }
            if (a.has("tags")) tags = a.strings("tags")
            a.numOrNull("importance")?.let { importance = it }
            a.strOrNull("status")?.let { status = it }
        }
        line(m ?: notFound("No memory #${a.int("id")}."), null)
    }

    tool("memory_verify", WRITE, "Checks remembered blocks in loaded chunks against the world and marks what is gone.", { number("radius", 1.0..512.0, default = 96.0) }) { a ->
        val memory = currentMemory()
        val result = ClientGame.withPlayer { _, p ->
            memory.memories().filter { m -> m.block != null && m.pos != null && p.here().distance(m.pos!!) <= a.num("radius") }.map { m ->
                val pos = BlockPos.containing(m.pos!!.x, m.pos!!.y, m.pos!!.z)
                val now = if (p.level().isLoaded(pos) && Sight.sees(pos)) (if (p.level().getBlockState(pos).id == m.block) "valid" else "gone") else null
                if (now != null) memory.update(m.id) { status = now }
                m to now
            }
        }
        "${result.count { it.second == "valid" }} still there, ${result.count { it.second == "gone" }} gone, ${result.count { it.second == null }} not loaded or out of sight" + result.filter { it.second == "gone" }.joinToString("") { "\ngone: ${line(it.first, null)}" }
    }

    goalTools()

    tool("plan_craft", READ, "What it takes to craft an item from your inventory: steps in order and what is missing. knownOnly uses only unlocked recipes, which is what craft_item can do.", {
        string("item"); int("count", 1..4096, default = 1); bool("knownOnly", default = false)
    }) { a ->
        val items = ClientGame.withPlayer { _, p -> p.items() }
        planCraft(fullId(a.str("item")), a.int("count"), items) { Recipes.of(it, a.bool("knownOnly")) }.text()
    }

    tool("get_recipes", READ, "The recipes that make an item.", { string("item") }) { a ->
        Recipes.of(fullId(a.str("item")), false).take(12).joinToString("\n") { r ->
            "${r.count} ${shortId(r.result)} by ${r.type}${if (r.width != null) " ${r.width}x${r.height}" else ""}${if (r.known) "" else " (locked)"}: " + r.ingredients.joinToString(" + ") { alts -> alts.take(3).joinToString("|", transform = ::shortId) + if (alts.size > 3) "|..." else "" }
        }.ifEmpty { "No recipe makes ${a.str("item")}." }
    }

    tool("explore_next", READ, "The best unexplored places to go next.", { int("count", 1..10, default = 3) }) { a ->
        val (at, yaw) = ClientGame.withPlayer { _, p -> p.here() to p.yRot.toDouble() }
        currentMemory().frontier(at, a.int("count")).joinToString("\n") { (c, from) -> "$c, ${relativeTo(yaw, c.x - at.x, 0.0, c.z - at.z)}, beside ${shortId(from.biome)}" }.ifEmpty { "The map is empty here; run observe first." }
    }
}

private fun where(pos: BlockPos, from: net.minecraft.world.phys.Vec3, yaw: Double) = relativeTo(yaw, pos.x + 0.5 - from.x, pos.y - from.y, pos.z + 0.5 - from.z)

private fun dev.mcpcraft.core.ToolGroup.goalTools() {
    tool("goal_add", WRITE, "Adds a goal, or a subgoal with parent. doneWhen is a condition you can check.", {
        string("title", max = 160); int("parent", optional = true); string("detail", max = 2000, optional = true); string("doneWhen", max = 300, optional = true)
        int("priority", -10..10, "Higher comes first.", default = 0); bool("activate", default = false)
    }) { a ->
        val g = currentMemory().addGoal(Goal(parent = a.intOrNull("parent"), title = a.str("title"), detail = a.strOrNull("detail").orEmpty(), doneWhen = a.strOrNull("doneWhen").orEmpty(), priority = a.int("priority"), status = if (a.bool("activate")) "active" else "pending"))
        "Added goal #${g.id}.\n${currentMemory().goalTree(false)}"
    }
    tool("goal_update", WRITE, "Changes a goal: status, outcome, text, priority or parent (0 makes it a main goal), or deletes it with its subgoals.", {
        int("id"); choice("status", "pending", "active", "done", "failed", "dropped", optional = true); string("outcome", max = 1000, optional = true); string("title", max = 160, optional = true)
        string("detail", max = 2000, optional = true); string("doneWhen", max = 300, optional = true); int("priority", -10..10, optional = true); int("parent", optional = true); bool("delete", default = false)
    }) { a -> updateGoal(a) }
    tool("goal_list", READ, "The goal tree with the next goal marked. all shows finished ones too.", { bool("all", default = false) }) { a -> currentMemory().goalTree(a.bool("all")) }
}

private fun updateGoal(a: Args): String {
    val memory = currentMemory()
    if (a.bool("delete")) {
        if (!memory.deleteGoal(a.int("id"))) notFound("No goal #${a.int("id")}.")
    } else {
        memory.updateGoal(a.int("id")) {
            a.strOrNull("status")?.let { status = it }
            a.strOrNull("outcome")?.let { outcome = it }
            a.strOrNull("title")?.let { title = it }
            a.strOrNull("detail")?.let { detail = it }
            a.strOrNull("doneWhen")?.let { doneWhen = it }
            a.intOrNull("priority")?.let { priority = it }
            a.intOrNull("parent")?.let { parent = it.takeIf { p -> p != 0 } }
        }
    }
    return memory.goalTree(false)
}
