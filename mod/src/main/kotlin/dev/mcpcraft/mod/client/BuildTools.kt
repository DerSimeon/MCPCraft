package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Args
import dev.mcpcraft.core.BlockSpec
import dev.mcpcraft.core.BuildPlan
import dev.mcpcraft.core.Cell
import dev.mcpcraft.core.Effect.OVERWRITE
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.WRITE
import dev.mcpcraft.core.Job
import dev.mcpcraft.core.JobFailed
import dev.mcpcraft.core.NavOptions
import dev.mcpcraft.core.NavPlanner
import dev.mcpcraft.core.Params
import dev.mcpcraft.core.Schematic
import dev.mcpcraft.core.Spot
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.child
import dev.mcpcraft.core.dataDir
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.block
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.level
import dev.mcpcraft.mod.onServer
import dev.mcpcraft.mod.spec
import dev.mcpcraft.mod.tools.currentMemory
import dev.mcpcraft.mod.tools.parseState
import net.minecraft.world.level.block.Block
import java.nio.file.Files

private const val PLAN_NAME = "^[A-Za-z0-9_.-]{1,60}$"
private const val FILE_NAME = "^[A-Za-z0-9_-][A-Za-z0-9_. -]{0,80}\\.schem$"
private val folder get() = dataDir.resolve("schematics")

private fun Params.placement() {
    vec("origin", "Lowest north-west corner after turning.", optional = true)
    int("rotate", 0..270, "0, 90, 180 or 270 degrees clockwise.", optional = true)
}

private fun rotation(a: Args) = a.intOrNull("rotate")?.also { if (it % 90 != 0) badRequest("rotate is 0, 90, 180 or 270.") }
private fun items() = ClientGame.withPlayer { _, p -> p.items() }

fun registerBuildTools(tools: ToolRegistry) = tools.group("agent") {
    tool("build_plan", WRITE, "Saves a building as text and checks it before a block is placed: size, materials, what is missing, mistakes. layers go bottom to top, rows north to south, characters west to east. palette maps one character to a block like oak_stairs[facing=east]; a space is anything, a dot must be empty. spots name cells to stand in, which build_verify connects. With only a name, shows a saved plan; other fields given alone change it.", {
        string("name", pattern = PLAN_NAME); placement()
        param("palette", obj("type" to "object", "additionalProperties" to obj("type" to "string", "maxLength" to 256)), "E.g. {\"S\": \"oak_stairs[facing=east]\"}.", optional = true)
        list("layers", obj("type" to "array", "items" to obj("type" to "string", "maxLength" to 64), "maxItems" to 64), optional = true, size = 1..64)
        list("spots", Params().apply { string("name", max = 40); position() }.schema(), "Positions count from the plan's own corner.", optional = true, size = 0..16)
    }) { a ->
        val memory = currentMemory()
        val at = ClientGame.withPlayer { _, p -> p.here() }
        val plan = if (a.has("layers")) BuildPlan(a.str("name"), at.dim, Cell(at.x.toInt(), at.y.toInt(), at.z.toInt())) else memory.plan(a.str("name")).let { BuildPlan(it.name, it.dim, it.origin, it.rotate, it.palette, it.layers, it.spots) }
        a.childOrNull("origin")?.let { plan.origin = it.block().cell(); plan.dim = at.dim }
        rotation(a)?.let { plan.rotate = it }
        a.json.child("palette")?.let { p -> plan.palette = p.entrySet().associate { it.key to it.value.asString } }
        if (a.has("layers")) plan.layers = a.json["layers"].asJsonArray.map { l -> l.asJsonArray.map { it.asString } }
        if (a.has("spots")) plan.spots = a.children("spots").map { Spot(it.str("name"), it.int("x"), it.int("y"), it.int("z")) }
        plan.palette.values.forEach { dev.mcpcraft.mod.tools.block(BlockSpec.parse(it).id) }
        plan.summary(items()).also { memory.savePlan(plan) }
    }

    tool("build_verify", READ, "Compares a plan with the world: wrong or missing blocks, cells that must be empty, and whether you can walk from the first spot to the others.", { string("name") }) { a -> verify(currentMemory().plan(a.str("name"))) }

    tool("build_structure", OVERWRITE, "Builds a plan as a job and repairs what is wrong. place uses the blocks you carry, like a player; set writes them directly, which needs singleplayer and enableWorldWrite.", {
        string("name"); choice("method", "place", "set", default = "place"); int("maxSeconds", 10..1800, default = 900); waitOption()
    }) { a ->
        val plan = currentMemory().plan(a.str("name"))
        val set = a.str("method") == "set"
        if (set) McpCraft.config.requireGroup("world_write")
        startJob("build_structure", plan.name, a) { job ->
            if (ClientGame.withPlayer { _, p -> p.level().id } != plan.dim) throw JobFailed("the plan is in ${plan.dim}")
            if (set) setBlocks(plan) else placeBlocks(job, plan, System.currentTimeMillis() + a.int("maxSeconds") * 1000L)
            verify(plan)
        }
    }

    tool("import_schematic", WRITE, "Turns a Sponge schematic (.schem, up to 64 blocks a side) from ~/.mcpcraft/schematics into a plan. Without file, lists the folder.", {
        string("file", pattern = FILE_NAME, optional = true); string("name", pattern = PLAN_NAME, optional = true); placement(); choice("air", "any", "empty", description = "Whether air in the file must stay empty.", default = "any")
    }) { a ->
        Files.createDirectories(folder)
        val file = a.strOrNull("file") ?: return@tool Files.list(folder).use { s -> s.map { it.fileName.toString() }.filter { it.endsWith(".schem") }.sorted().toList() }.joinToString("\n").ifEmpty { "No .schem files in $folder." }
        val path = folder.resolve(file)
        if (!Files.isRegularFile(path)) notFound("There is no $file in $folder.")
        if (Files.size(path) > 8 * 1024 * 1024) badRequest("$file is larger than 8 MB.")
        val at = ClientGame.withPlayer { _, p -> p.here() }
        val origin = a.childOrNull("origin")?.block()?.cell() ?: Cell(at.x.toInt(), at.y.toInt(), at.z.toInt())
        val plan = Schematic.read(Files.readAllBytes(path)).toPlan(a.strOrNull("name") ?: file.removeSuffix(".schem").replace(' ', '_'), at.dim, origin, rotation(a) ?: 0, a.str("air") == "empty")
        currentMemory().savePlan(plan)
        plan.summary(items())
    }

    tool("export_schematic", WRITE, "Writes a plan as a .schem file for WorldEdit, Litematica and others.", { string("name"); string("file", pattern = FILE_NAME); bool("overwrite", default = false) }) { a ->
        val path = folder.resolve(a.str("file"))
        if (Files.exists(path) && !a.bool("overwrite")) fail("exists", "${a.str("file")} exists; set overwrite to replace it.")
        Files.createDirectories(folder)
        Files.write(path, Schematic.of(currentMemory().plan(a.str("name"))).write())
        "Wrote $path."
    }
}

private const val HIDDEN = "out of sight"

private fun wrong(cells: Map<Cell, BlockSpec?>): List<Pair<Cell, String>> = ClientGame.withPlayer { _, p ->
    cells.mapNotNull { (cell, wanted) ->
        if (!p.level().isLoaded(cell.block())) return@mapNotNull cell to "not loaded"
        if (!Sight.sees(cell.block())) return@mapNotNull cell to HIDDEN
        val now = p.level().getBlockState(cell.block())
        if (if (wanted == null) now.canBeReplaced() else wanted.matches(now.spec)) null else cell to "${now.spec} instead of ${wanted ?: "nothing"}"
    }
}

private fun verify(plan: BuildPlan): String {
    val cells = plan.cells()
    val (hidden, problems) = wrong(cells).partition { it.second == HIDDEN }
    val spots = plan.worldSpots()
    val unreachable = ClientGame.withPlayer { _, p ->
        val walker = NavPlanner(NavOptions(dig = false, pillar = false), NavView(p))
        spots.drop(1).filter { walker.findPath(spots[0].second, it.second, 0.9) == null }.map { it.first }
    }
    return buildList {
        add("${plan.name}: ${cells.size - problems.size - hidden.size} of ${cells.size} cells right${if (hidden.isEmpty()) "" else ", ${hidden.size} out of sight"}")
        problems.take(20).forEach { (cell, text) -> add("  $cell: $text") }
        if (problems.size > 20) add("  +${problems.size - 20} more")
        if (spots.size > 1) add(if (unreachable.isEmpty()) "all spots are connected" else "cannot be walked to from ${spots[0].first}: ${unreachable.joinToString()}")
    }.joinToString("\n")
}

private fun setBlocks(plan: BuildPlan) = onServer { s ->
    val level = s.level(plan.dim)
    for ((cell, spec) in plan.cells()) {
        val wanted = level.parseState(spec?.toString() ?: "air")
        if (spec?.matches(level.getBlockState(cell.block()).spec) != true) level.setBlock(cell.block(), wanted, Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE)
    }
}

private fun placeBlocks(job: Job, plan: BuildPlan, end: Long) {
    val cells = plan.cells()
    // Torches, doors and the like hang on other blocks, so each pass may make the next one possible.
    var before = Int.MAX_VALUE
    val tried = HashSet<Cell>()
    while (true) {
        val todo = wrong(cells).filter { it.second != HIDDEN || it.first !in tried }.map { it.first }.sortedWith(compareBy({ it.y }, { Body.body { p -> it.distance(Navigator.feet(p)) } }))
        if (todo.isEmpty() || todo.size >= before) return
        before = todo.size
        todo.forEachIndexed { i, cell ->
            if (System.currentTimeMillis() > end) throw JobFailed("time ran out with ${todo.size - i} cells left")
            job.progress = "${todo.size - i} cells left"
            tried += cell
            fix(cell, cells[cell])?.let { job.note("$cell: $it") }
        }
    }
}

/** Makes one cell right; returns the problem when that failed. */
private fun fix(cell: Cell, wanted: BlockSpec?): String? {
    val pos = cell.block()
    val right = { Body.body { p -> Sight.sees(pos) && wanted != null && wanted.matches(p.level().getBlockState(pos).spec) } }
    if (right()) return null
    if (!approach(cell, 0)) return "cannot get there"
    if (Body.body { !Sight.sees(pos) }) return HIDDEN
    if (right()) return null
    val now = Body.body { p -> p.level().getBlockState(pos) }
    if (!now.canBeReplaced()) Body.dig(pos).let { if (it != "broken") return it }
    if (wanted == null) return null
    if (!Body.hold(BuildPlan.itemOf(wanted.id))) return "no ${wanted.id} left"
    var problem: String? = null
    // From another side other clicks are possible, and the player may stand in the way.
    for (side in 0..4) {
        if (side > 0 && !approach(cell, side)) continue
        problem = Body.place(pos, wanted) ?: return null
        if (problem == "NO_SUPPORT" || problem == "OCCUPIED") return problem
    }
    return problem
}

private fun approach(cell: Cell, side: Int): Boolean {
    val inReach = { Body.body { p -> p.isWithinBlockInteractionRange(cell.block(), -0.5) } }
    val careful = NavOptions(dig = false, pillar = false)
    if (side == 0) return inReach() || Body.walk(cell, 3.0, careful, seconds = 60) == "reached" && inReach()
    val (dx, dz) = listOf(2 to 0, -2 to 0, 0 to 2, 0 to -2)[side - 1]
    return Body.walk(cell.side(dx, dz), 1.0, careful, seconds = 20) == "reached" && inReach()
}
