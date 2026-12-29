package dev.mcpcraft.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class AgentTest {
    private fun craft(type: String, result: String, count: Int, vararg slots: String) = Recipe(type, "minecraft:$result", count, slots.map { s -> s.split('|').map { "minecraft:$it" } })
    private val recipes = listOf(
        craft("crafting", "oak_planks", 4, "oak_log"), craft("crafting", "birch_planks", 4, "birch_log"),
        craft("crafting", "stick", 4, "oak_planks|birch_planks", "oak_planks|birch_planks"),
        craft("crafting", "iron_pickaxe", 1, "iron_ingot", "iron_ingot", "iron_ingot", "stick", "stick"),
        craft("crafting", "iron_ingot", 9, "iron_block"), craft("crafting", "iron_block", 1, *Array(9) { "iron_ingot" }),
        craft("smelting", "iron_ingot", 1, "raw_iron"),
    ).groupBy { it.result }
    private fun plan(item: String, vararg have: Pair<String, Int>) = planCraft("minecraft:$item", 1, have.associate { "minecraft:${it.first}" to it.second }) { recipes[it].orEmpty() }

    @Test fun `crafts intermediates from what is there`() {
        val p = plan("iron_pickaxe", "iron_ingot" to 3, "birch_log" to 1)
        assertEquals(emptyMap<String, Int>(), p.missing, p.text())
        assertEquals(listOf("birch_planks", "stick", "iron_pickaxe"), p.steps.map { shortId(it.recipe.result) })
    }

    @Test fun `reports raw materials and does not loop`() {
        val p = plan("iron_pickaxe")
        assertTrue(p.missing.keys.all { shortId(it) in setOf("raw_iron", "iron_block", "oak_log") }, p.text())
        assertEquals(3, plan("iron_pickaxe", "raw_iron" to 3, "stick" to 2).steps.first { it.recipe.type == "smelting" }.times)
        assertEquals(mapOf("minecraft:dirt" to 1), plan("dirt").missing)
    }

    @Test fun `memory is searched, ranked and kept`(@TempDir dir: Path) {
        val file = dir.resolve("w.json")
        val here = Place(x = 0.0, y = 64.0, z = 0.0)
        WorldMemory(file).apply {
            remember(Memory(title = "Iron cave", kind = "place", pos = Place(x = 500.0, y = 20.0, z = 0.0)))
            remember(Memory(title = "Iron vein by the lake", kind = "place", pos = Place(x = 10.0, y = 60.0, z = 0.0)))
            remember(Memory(title = "Player likes birch"))
            assertEquals(listOf(2, 1), recall("iron", here).map { it.first.id })
            assertEquals(listOf(2), recall("iron", here, radius = 50.0).map { it.first.id })
            val chest = Place(x = 3.0, y = 64.0, z = 3.0)
            assertEquals(1, observePlaces(mapOf(chest to "minecraft:chest")) { true }.first.size)
            assertEquals(1, observePlaces(emptyMap()) { it == chest }.second.size)
            flush()
        }
        assertEquals(4, WorldMemory(file).memories().size)
        assertEquals("gone", WorldMemory(file).memory(4)!!.status)
    }

    @Test fun `goals form a tree with one next step`(@TempDir dir: Path) {
        val w = WorldMemory(dir.resolve("w.json"))
        val root = w.addGoal(Goal(title = "House"))
        val wood = w.addGoal(Goal(title = "Wood", parent = root.id))
        val walls = w.addGoal(Goal(title = "Walls", parent = root.id, priority = 5))
        assertEquals(walls.id, w.nextGoal()!!.id)
        w.updateGoal(walls.id) { status = "done" }
        assertEquals(wood.id, w.nextGoal()!!.id)
        assertThrows(ToolError::class.java) { w.updateGoal(root.id) { parent = wood.id } }
        assertNull(w.goals().first { it.id == root.id }.parent)
        w.deleteGoal(root.id)
        assertTrue(w.goals().isEmpty())
    }

    @Test fun `the map finds frontiers`(@TempDir dir: Path) {
        val w = WorldMemory(dir.resolve("w.json"))
        val here = Place(x = 8.0, y = 64.0, z = 8.0)
        w.observeChunks(here.dim, listOf(ChunkNote(0, 0, 64, "plains"), ChunkNote(1, 0, null, "ocean")))
        assertFalse(w.frontier(here, 1).single().first.x == 40)
        val first = w.frontier(here, 1).single().first
        w.markUnreachable(here.dim, first)
        assertFalse(w.frontier(here, 10).any { it.first == first })
        assertEquals("@~?", w.map(here, 1).first[1].drop(1) + "?")
    }

    @Test fun `events page without gaps`() {
        val log = EventLog(3)
        repeat(5) { log.emit(if (it % 2 == 0) "a" else "b", "n" to it) }
        val page = log.recent(1, sinceId = 3)
        assertEquals(4L, page["lastId"].asLong)
        assertTrue(page["more"].asBoolean)
        assertEquals(2, log.recent(10, setOf("a")).getAsJsonArray("events").size())
    }

    @Test fun `supervised actions expire, stop and block until settled`() {
        var time = 0L
        var world = "w"
        val s = Supervisor({ world }) { time }
        fun outcome(before: () -> Unit) = s.run("set", "x") { before(); it.admit(); obj("block" to "stone") }.string("outcome")
        assertEquals("applied", outcome {})
        assertEquals("not_applied", outcome { time += 5000 })
        assertEquals("not_applied", outcome { world = "other" })
        assertEquals("not_applied", outcome { s.stop() })
        val pending = s.run("join", "x") { it.admit(); throw Supervisor.Pending("joining") }
        assertEquals("unreconciled", assertThrows(ToolError::class.java) { outcome {} }.code)
        assertEquals("pending", s.reconcile(pending.string("actionId")!!, false).string("outcome"))
        assertEquals("acknowledged", s.reconcile(pending.string("actionId")!!, true).string("outcome"))
        assertEquals("applied", outcome {})
    }

    @Test fun `jobs report, fail and cancel`() {
        var released = 0
        val jobs = Jobs({ released++ }) { _, _ -> }
        assertTrue("done" in jobs.start("a", "x", 5.0) { "fine" })
        assertTrue("result: too far" in jobs.start("b", "x", 5.0) { throw JobFailed("too far") })
        jobs.start("c", "x", null) { it.sleep(60_000); "" }
        assertEquals("busy", assertThrows(ToolError::class.java) { jobs.start("d", "x", null) { "" } }.code)
        assertNotNull(jobs.cancel())
        assertTrue("cancelled" in jobs.status(null, 1.0))
        assertEquals(2, released)
    }

    @Test fun `logs are filtered and redacted`(@TempDir dir: Path) {
        Files.createDirectories(dir.resolve("logs"))
        Files.writeString(dir.resolve("logs/latest.log"), "[10:00:00] [main/INFO]: Connecting to play.example.com, 25565\n[10:00:01] [main/ERROR]: Boom at 10.1.2.3\njava.lang.Error\n\tat x\n[10:00:02] [main/INFO]: ok\n")
        val logs = Logs(dir)
        assertEquals(listOf("[10:00:01] [main/ERROR]: Boom at <ip>\njava.lang.Error\n\tat x"), logs.read("latest", "WARN", null, 10))
        assertTrue("example.com" !in logs.read("latest", null, null, 10)[0])
        assertEquals("~/x", Logs.redact("/home/me/x", "/home/me"))
    }
}
