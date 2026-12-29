package dev.mcpcraft.core

import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.hypot
import kotlin.math.ln

/** Everything the agent keeps about one world, in one JSON file that is written behind. */
class WorldMemory(private val file: Path) {
    private val data: WorldData = if (Files.exists(file)) gson.fromJson(Files.readString(file), WorldData::class.java) else WorldData()
    private var dirty = false
    var heading: Pair<Double, Double>? = null

    @Synchronized
    private fun <T> change(body: WorldData.() -> T): T = data.body().also { dirty = true }

    @Synchronized
    private fun <T> read(body: WorldData.() -> T): T = data.body()

    @Synchronized
    fun flush() {
        if (!dirty) return
        writePrivate(file, gson.toJson(data))
        dirty = false
    }

    // --- memories -----------------------------------------------------------------------------

    fun remember(m: Memory): Memory = change {
        m.id = nextId++
        m.created = System.currentTimeMillis()
        m.seen = m.created
        memories += m
        m
    }

    fun memory(id: Int): Memory? = read { memories.find { it.id == id } }
    fun memories(): List<Memory> = read { memories.toList() }
    fun forget(id: Int): Boolean = change { memories.removeAll { it.id == id } }
    fun update(id: Int, body: Memory.() -> Unit): Memory? = change { memories.find { it.id == id }?.apply(body) }

    /** Best matches first: words (BM25), then nearness, freshness and importance. */
    fun recall(
        query: String? = null, near: Place? = null, radius: Double? = null, kind: String? = null,
        tags: List<String> = emptyList(), gone: Boolean = false, limit: Int = 10,
    ): List<Pair<Memory, Double?>> = read {
        val pool = memories.filter { m ->
            (gone || m.status != "gone") && (kind == null || m.kind == kind) && m.tags.containsAll(tags) &&
                (radius == null || near != null && m.pos != null && near.distance(m.pos!!) <= radius)
        }
        val documents = pool.associateWith { words("${it.title} ${it.title} ${it.tags.joinToString(" ")} ${it.body} ${it.block.orEmpty()} ${it.items?.keys?.joinToString(" ").orEmpty()}") }
        val average = documents.values.map { it.size }.average().takeIf { it > 0 } ?: 1.0
        val terms = query?.let(::words)?.toSet().orEmpty()
        val now = System.currentTimeMillis()
        pool.mapNotNull { m ->
            val document = documents.getValue(m)
            var score = 0.0
            for (term in terms) {
                val hits = document.count { it.startsWith(term) }
                if (hits == 0) continue
                val containing = documents.values.count { d -> d.any { it.startsWith(term) } }
                val rarity = ln(1 + (pool.size - containing + 0.5) / (containing + 0.5))
                score += rarity * hits * 2.2 / (hits + 1.2 * (0.25 + 0.75 * document.size / average))
            }
            if (terms.isNotEmpty() && score == 0.0) return@mapNotNull null
            val distance = m.pos?.let { p -> near?.distance(p)?.takeIf { it < Double.MAX_VALUE } }
            if (distance != null) score += 1 / (1 + distance / 64)
            score += 0.5 * m.importance + 0.3 / (1 + (now - m.seen) / 86_400_000.0)
            Triple(m, distance, score)
        }.sortedByDescending { it.third }.take(limit).map { it.first to it.second }
    }

    /** Merges the places seen by a scan: new ones are added, vanished ones marked gone. Returns both titles. */
    fun observePlaces(seen: Map<Place, String>, scanned: (Place) -> Boolean): Pair<List<String>, List<String>> = change {
        val added = mutableListOf<String>()
        val vanished = mutableListOf<String>()
        val known = memories.filter { it.block != null && it.pos != null }.associateBy { it.pos!! }
        for ((place, block) in seen) {
            val m = known[place]
            if (m != null) {
                m.seen = System.currentTimeMillis()
                m.status = "valid"
                m.block = block
            } else {
                val kind = if (CONTAINER.containsMatchIn(block)) "container" else "place"
                remember(Memory(kind = kind, title = shortId(block), pos = place, block = block, tags = placeTags(block), importance = 0.3))
                added += "${shortId(block)} @ ${place.text()}"
            }
        }
        for ((place, m) in known) {
            if (m.status != "gone" && place !in seen && scanned(place)) {
                m.status = "gone"
                vanished += "${m.title} @ ${place.text()}"
            }
        }
        added to vanished
    }

    fun recordContainer(place: Place, block: String, items: Map<String, Int>): Memory = change {
        val m = memories.find { it.pos == place && it.block != null }
            ?: remember(Memory(kind = "container", title = shortId(block), pos = place, tags = placeTags(block)))
        m.block = block
        m.items = items
        m.kind = "container"
        m.status = "valid"
        m.seen = System.currentTimeMillis()
        m
    }

    // --- goals --------------------------------------------------------------------------------

    fun goals(): List<Goal> = read { goals.toList() }

    fun addGoal(g: Goal): Goal = change {
        if (g.parent != null && goals.none { it.id == g.parent }) notFound("No goal #${g.parent} to add this under.")
        g.id = nextId++
        goals += g
        g
    }

    fun updateGoal(id: Int, body: Goal.() -> Unit): Goal = change {
        val g = goals.find { it.id == id } ?: notFound("No goal #$id.")
        val before = g.parent
        g.body()
        var up = g.parent
        while (up != null) {
            if (up == id) {
                g.parent = before
                badRequest("Goal #$id cannot be moved under itself.")
            }
            up = (goals.find { it.id == up } ?: run { g.parent = before; notFound("No goal #$up.") }).parent
        }
        g
    }

    fun deleteGoal(id: Int): Boolean = change {
        val doomed = mutableSetOf(id)
        while (goals.any { it.parent in doomed && doomed.add(it.id) }) { /* collect the whole subtree */ }
        goals.removeAll { it.id in doomed }
    }

    /** The goal to work on: down the tree along active and high-priority goals to the first open leaf. */
    fun nextGoal(): Goal? = read {
        fun descend(parent: Int?): Goal? = goals.filter { it.parent == parent && it.open }
            .sortedWith(compareBy<Goal> { it.status != "active" }.thenByDescending { it.priority }.thenBy { it.id })
            .firstNotNullOfOrNull { g -> if (goals.any { it.parent == g.id && it.open }) descend(g.id) else g }
        descend(null)
    }

    fun goalTree(all: Boolean): String = read {
        val next = nextGoal()?.id
        val lines = mutableListOf<String>()
        fun show(parent: Int?, depth: Int) {
            for (g in goals.filter { it.parent == parent }.sortedWith(compareByDescending<Goal> { it.priority }.thenBy { it.id })) {
                if (!all && g.status in setOf("done", "failed", "dropped")) continue
                lines += "  ".repeat(depth) + "#${g.id} [${g.status}] ${g.title}" +
                    (if (g.doneWhen.isNotEmpty()) " (done when: ${g.doneWhen})" else "") +
                    (if (g.outcome.isNotEmpty()) " = ${g.outcome}" else "") + if (g.id == next) "  <- next" else ""
                show(g.id, depth + 1)
            }
        }
        show(null, 0)
        lines.joinToString("\n").ifEmpty { "No goals. Add one with goal_add." }
    }

    // --- map ----------------------------------------------------------------------------------

    private fun key(dim: String, x: Int, z: Int) = "$dim $x $z"

    fun observeChunks(dim: String, seen: List<ChunkNote>): Int = change {
        seen.count { c ->
            c.seen = System.currentTimeMillis()
            unreachable.remove(key(dim, c.x, c.z))
            chunks.put(key(dim, c.x, c.z), c) == null
        }
    }

    fun chunk(dim: String, x: Int, z: Int): ChunkNote? = read { chunks[key(dim, x, z)] }
    val chunkCount: Int get() = read { chunks.size }

    /** Chunks where scans counted blocks matching [terms], nearest first. */
    fun resources(at: Place, terms: List<String>, limit: Int = 5): List<Pair<ChunkNote, Map<String, Int>>> = read {
        chunks.entries.filter { it.key.startsWith("${at.dim} ") }.mapNotNull { (_, c) ->
            val found = c.counts.filterKeys { id -> terms.any { it in id } }
            if (found.isEmpty()) null else c to found
        }.sortedBy { (c, _) -> hypot(c.x * 16 + 8 - at.x, c.z * 16 + 8 - at.z) }.take(limit)
    }

    /** Unmapped chunks beside mapped ones, best first: near, straight on, and not across water. */
    fun frontier(at: Place, limit: Int): List<Pair<Cell, ChunkNote>> = read {
        val best = HashMap<Pair<Int, Int>, Pair<Double, ChunkNote>>()
        for ((k, c) in chunks) {
            if (!k.startsWith("${at.dim} ")) continue
            for ((dx, dz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                val x = c.x + dx; val z = c.z + dz
                if (key(at.dim, x, z) in chunks || key(at.dim, x, z) in unreachable) continue
                val ox = x * 16 + 8 - at.x; val oz = z * 16 + 8 - at.z
                val d = hypot(ox, oz)
                var cost = d
                if (c.y == null || "ocean" in c.biome || "river" in c.biome) cost += 200
                heading?.let { (hx, hz) -> if (d > 0) cost -= 48 * (ox * hx + oz * hz) / d }
                val before = best[x to z]
                if (before == null || cost < before.first) best[x to z] = cost to c
            }
        }
        best.entries.sortedBy { it.value.first }.take(limit)
            .map { (at2, v) -> Cell(at2.first * 16 + 8, v.second.y ?: at.y.toInt(), at2.second * 16 + 8) to v.second }
    }

    fun markUnreachable(dim: String, target: Cell) = change { unreachable += key(dim, target.x shr 4, target.z shr 4) }

    /** North-up map, one character per chunk. */
    fun map(at: Place, radius: Int): Pair<List<String>, String> = read {
        val cx = Math.floorDiv(at.x.toInt(), 16); val cz = Math.floorDiv(at.z.toInt(), 16)
        val marks = HashMap<Pair<Int, Int>, Char>()
        for (m in memories) {
            val p = m.pos ?: continue
            if (p.dim != at.dim || m.status == "gone") continue
            val glyph = when {
                "base" in m.tags -> 'B'
                "death" in m.tags -> '!'
                "portal" in m.tags -> 'P'
                m.kind == "container" -> 'C'
                "workstation" in m.tags -> 'W'
                m.block == null -> '+'
                else -> continue
            }
            marks.merge(Math.floorDiv(p.x.toInt(), 16) to Math.floorDiv(p.z.toInt(), 16), glyph) { a, b -> if (GLYPHS.indexOf(a) <= GLYPHS.indexOf(b)) a else b }
        }
        val rows = (cz - radius..cz + radius).map { z ->
            (cx - radius..cx + radius).joinToString("") { x ->
                val c = chunks[key(at.dim, x, z)]
                when {
                    x == cx && z == cz -> "@"
                    marks[x to z] != null -> marks.getValue(x to z).toString()
                    c == null -> "?"
                    c.counts.keys.any { "diamond" in it || "ancient_debris" in it } -> "*"
                    else -> terrain(c)
                }
            }
        }
        rows to "@ you, B base, ! death, P portal, + place, C storage, W workstation, * diamonds or debris, ~ water, T forest, ^ mountain, : desert, . other, ? unexplored"
    }

    private fun terrain(c: ChunkNote): String = when {
        listOf("ocean", "river", "swamp").any { it in c.biome } -> "~"
        listOf("forest", "taiga", "jungle", "grove").any { it in c.biome } -> "T"
        listOf("peak", "slope", "hill", "windswept").any { it in c.biome } -> "^"
        listOf("desert", "badlands", "beach").any { it in c.biome } -> ":"
        else -> "."
    }

    // --- plans and skills ---------------------------------------------------------------------

    fun plan(name: String): BuildPlan = read { plans[name] } ?: notFound("No plan named \"$name\". Create it with build_plan.")
    fun savePlan(plan: BuildPlan) = change { plans[plan.name] = plan }

    fun skills(): List<Skill> = read { skills.values.toList() }
    fun skill(name: String): Skill = read { skills[name] } ?: notFound("No skill named \"$name\". list_skills shows the saved ones.")
    fun saveSkill(s: Skill): Boolean = change { skills.put(s.name, s) == null }
    fun deleteSkill(name: String): Boolean = change { skills.remove(name) != null }
    fun recordRun(name: String, ok: Boolean) = change { skills[name]?.apply { runs++; lastOk = ok } }

    companion object {
        private const val GLYPHS = "B!P+CW"
        private val CONTAINER = Regex("chest|barrel|shulker_box|furnace|smoker|hopper|dispenser|dropper|crafter|brewing_stand")
        private fun words(text: String) = Regex("[a-z0-9]+").findAll(text.lowercase()).map { it.value }.filter { it != "minecraft" }.toList()
        private fun placeTags(block: String) = when {
            "portal" in block -> listOf("portal")
            "bed" in block && "bedrock" !in block -> listOf("bed")
            "table" in block || "anvil" in block || "furnace" in block || "smoker" in block || "stonecutter" in block || "grindstone" in block || "loom" in block -> listOf("workstation")
            else -> emptyList()
        }
    }
}
