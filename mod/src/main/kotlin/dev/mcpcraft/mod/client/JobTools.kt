package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Args
import dev.mcpcraft.core.Cell
import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.OVERWRITE
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.Job
import dev.mcpcraft.core.JobFailed
import dev.mcpcraft.core.NavOptions
import dev.mcpcraft.core.Params
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.fullId
import dev.mcpcraft.core.group
import dev.mcpcraft.core.itemsText
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.planCraft
import dev.mcpcraft.core.shortId
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.compat.clickSlot
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.tools.currentMemory
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.item.crafting.display.RecipeDisplayId
import net.minecraft.world.level.levelgen.Heightmap

fun Params.waitOption() = number("waitSeconds", 0.0..50.0, "Wait this long for the end before answering.", default = 20.0)

fun startJob(kind: String, summary: String, a: Args, run: (Job) -> String): String {
    if (ClientGame.paused) fail("paused", "The player paused the AI.")
    return McpCraft.jobs.start(kind, summary, a.num("waitSeconds"), run)
}

fun registerJobTools(tools: ToolRegistry) = tools.group("agent") {
    tool("travel_to", STEER, "Goes to coordinates or a remembered place as a job, however far, and reports how it ended.", {
        position(optional = true); int("place", description = "Memory id.", optional = true); number("reach", 0.5..16.0, default = 2.0)
        bool("sprint", default = true); bool("allowDig", default = true); bool("allowPillar", default = true); waitOption()
    }) { a ->
        val at = ClientGame.withPlayer { _, p -> p.here() }
        val place = a.intOrNull("place")?.let { currentMemory().memory(it)?.pos ?: notFound("Memory #$it has no position.") }
        if (place != null && place.dim != at.dim) fail("other_dimension", "That place is in ${place.dim}; go through a portal first.")
        if (place == null && !(a.has("x") && a.has("z"))) badRequest("Give x and z, or place.")
        val x = Math.floor(place?.x ?: a.num("x")).toInt()
        val z = Math.floor(place?.z ?: a.num("z")).toInt()
        val y = place?.y?.toInt() ?: a.numOrNull("y")?.toInt()
        startJob("travel_to", "$x ${y ?: "surface"} $z", a) { job -> travel(job, x, y, z, a.num("reach"), NavOptions(a.bool("allowDig"), a.bool("allowPillar")), a.bool("sprint")) }
    }

    tool("explore", STEER, "Walks to unexplored land as a job, mapping on the way.", { int("legs", 1..20, default = 4); waitOption() }) { a ->
        startJob("explore", "${a.int("legs")} legs", a) { job -> explore(job, a.int("legs")) }
    }

    tool("collect_blocks", OVERWRITE, "Finds, mines and picks up blocks as a job, with the best tool in the hotbar. Give every variant, e.g. iron_ore and deepslate_iron_ore.", {
        strings("blocks", size = 1..32); int("count", 1..256); int("radius", 8..128, default = 48); int("maxSeconds", 10..1800, default = 300)
        bool("dig", "Tunnel to buried blocks. On someone else's server only visible blocks are found, unless it allows more.", default = true); waitOption()
    }) { a ->
        val ids = a.strings("blocks").map(::fullId).toSet().onEach { dev.mcpcraft.mod.tools.block(it) }
        startJob("collect_blocks", "${a.int("count")} ${ids.joinToString(transform = ::shortId)}", a) { job -> collect(job, ids, a.int("count"), a.int("radius"), a.int("maxSeconds"), a.bool("dig")) }
    }

    tool("craft_item", ACT, "Crafts an item with everything that must be crafted before it, as a job. Uses the crafting table nearby or places one you carry. Needs unlocked recipes; smelting is left to you.", {
        string("item"); int("count", 1..640, default = 1); waitOption()
    }) { a ->
        val item = fullId(a.str("item"))
        startJob("craft_item", "${a.int("count")} ${shortId(item)}", a) { job -> craft(job, item, a.int("count")) }
    }

    tool("job_status", READ, "The running or last job, waiting up to waitSeconds for its end.", { int("id", optional = true); waitOption() }) { a -> McpCraft.jobs.status(a.intOrNull("id"), a.num("waitSeconds")) }
    tool("job_cancel", STEER, "Stops the running job.", { int("id", optional = true) }) { a -> McpCraft.jobs.cancel(a.intOrNull("id"))?.text() ?: "No such job is running." }
}

private fun surface(x: Int, z: Int): Int = Body.body { p ->
    val pos = BlockPos(x, p.blockPosition().y, z)
    if (p.level().isLoaded(pos) && !p.level().dimensionType().hasCeiling()) p.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) else currentMemory().chunk(p.level().id, x shr 4, z shr 4)?.y ?: p.blockPosition().y
}

private fun travel(job: Job, x: Int, y: Int?, z: Int, reach: Double, options: NavOptions, sprint: Boolean): String {
    var last = Double.MAX_VALUE
    while (true) {
        // The height of land that is not loaded yet is only known on arrival.
        val target = Cell(x, y ?: surface(x, z), z)
        val distance = Body.body { p -> Navigator.feet(p).distance(target) }
        job.progress = "${distance.toInt()} blocks to go"
        val result = Body.walk(target, reach, options, sprint)
        val left = Body.body { p -> Navigator.feet(p).distance(target) }
        if (result == "reached" && (y != null || surface(x, z) == target.y || left <= reach)) return "arrived at ${Body.body { it.here().text() }}"
        if (left > last - 4) throw JobFailed("$result, ${left.toInt()} blocks away at ${Body.body { it.here().text() }}")
        last = left
        job.note("$result with ${left.toInt()} blocks left, going on")
    }
}

private fun explore(job: Job, legs: Int): String {
    val memory = currentMemory()
    job.note(observe(6).second.lines().first())
    var walked = 0
    for (leg in 1..legs) {
        val at = Body.body { it.here() }
        val target = memory.frontier(at, 1).firstOrNull()?.first ?: break
        job.progress = "leg $leg of $legs to $target"
        // Any spot in that chunk will do.
        val result = Body.walk(Cell(target.x, surface(target.x, target.z), target.z), 12.0, seconds = 120)
        val now = Body.body { it.here() }
        val d = Math.hypot(now.x - at.x, now.z - at.z)
        if (result == "reached") walked++
        else memory.markUnreachable(at.dim, target)
        if (d > 1) memory.heading = (now.x - at.x) / d to (now.z - at.z) / d
        job.note("leg $leg: $result at ${now.text()}; ${observe(6).second.lines().first()}")
    }
    if (walked == 0) throw JobFailed("no frontier could be reached")
    return "$walked of $legs legs, now at ${Body.body { it.here().text() }}, ${memory.chunkCount} chunks mapped"
}

private fun collect(job: Job, ids: Set<String>, count: Int, radius: Int, maxSeconds: Int, dig: Boolean): String {
    val end = System.currentTimeMillis() + maxSeconds * 1000L
    val before = Body.body { it.items() }
    val skipped = HashSet<BlockPos>()
    var broken = 0
    fun gained() = Body.body { it.items() }.mapValues { (id, n) -> n - (before[id] ?: 0) }.filterValues { it > 0 }
    while (broken < count) {
        if (System.currentTimeMillis() > end) return "time ran out: $broken of $count mined, gained ${itemsText(gained()).ifEmpty { "nothing" }}"
        job.progress = "$broken of $count mined"
        val target = Body.body { p ->
            Scan.around(p, radius / 16 + 1, ids, 256).found.firstOrNull { it.pos !in skipped && (dig || it.exposed) && it.pos.closerToCenterThan(p.position(), radius.toDouble()) }?.pos
        } ?: if (broken == 0) throw JobFailed("no reachable ${ids.joinToString(transform = ::shortId)} within $radius blocks${if (Sight.unlimited) "" else " in sight; this server does not allow finding hidden ones"}; explore first") else return "only $broken of $count found, gained ${itemsText(gained())}"
        val inReach = { Body.body { p -> p.isWithinBlockInteractionRange(target, -0.3) } }
        if (!inReach()) Body.walk(target.cell(), 3.0, NavOptions(dig = dig), seconds = 90)
        val result = if (inReach()) Body.dig(target) else "out_of_reach"
        if (result == "broken") {
            broken++
            Thread.sleep(300) // drops need a moment to appear
            Body.pickUp(target, 4.0, dig)
        } else {
            skipped += target
            job.note("skipped ${target.toShortString()}: $result")
        }
    }
    return "$broken mined, gained ${itemsText(gained()).ifEmpty { "nothing; the tool may be too weak" }}"
}

private fun craft(job: Job, item: String, count: Int): String {
    val plan = planCraft(item, count, Body.body { it.items() }) { Recipes.of(it, true).filter { r -> r.type == "crafting" && r.display != null } }
    if (plan.steps.isEmpty()) throw JobFailed("no unlocked crafting recipe makes ${shortId(item)}; see get_recipes")
    if (plan.missing.isNotEmpty()) throw JobFailed("missing ${itemsText(plan.missing)}")
    if (item != TABLE && plan.steps.any { it.recipe.needsTable } && nearTable() == null && Body.body { TABLE !in it.items() }) {
        job.note(craft(job, TABLE, 1))
        return craft(job, item, count) // the table used up some wood
    }
    val had = Body.body { it.items()[item] ?: 0 }
    var placed: BlockPos? = null
    if (plan.steps.any { it.recipe.needsTable }) placed = openTable(job)
    try {
        for (step in plan.steps) {
            job.progress = "crafting ${step.times * step.recipe.count} ${shortId(step.recipe.result)}"
            repeat(step.times) { craftOnce(step.recipe.display!!, step.recipe.result) }
            job.note("${step.times * step.recipe.count} ${shortId(step.recipe.result)}")
        }
    } finally {
        ClientGame.withPlayer { _, p -> if (p.containerMenu !== p.inventoryMenu) p.closeContainer() }
    }
    // Take a table back that was only put down for this.
    if (placed != null && Body.dig(placed) == "broken") { Thread.sleep(300); Body.pickUp(placed, 3.0) }
    return "crafted ${Body.body { it.items()[item] ?: 0 } - had} ${shortId(item)}"
}

private fun craftOnce(recipe: Int, result: String) {
    Body.body { p -> Minecraft.getInstance().gameMode!!.handlePlaceRecipe(p.containerMenu.containerId, RecipeDisplayId(recipe), false) }
    if (!waitFor(3_000) { Body.body { p -> p.containerMenu.slots[0].item.let { !it.isEmpty && it.id == result } } }) throw JobFailed("the server did not lay out the recipe for ${shortId(result)}")
    Body.body { p -> Minecraft.getInstance().gameMode!!.clickSlot(p.containerMenu.containerId, 0, 0, "QUICK_MOVE", p) }
    if (!waitFor(3_000) { Body.body { p -> p.containerMenu.slots[0].item.isEmpty } }) throw JobFailed("the inventory is full")
    Thread.sleep(100)
}

private const val TABLE = "minecraft:crafting_table"

private fun nearTable(): BlockPos? = Body.body { p -> Scan.around(p, 2, setOf(TABLE)).found.firstOrNull { it.pos.closerToCenterThan(p.position(), 32.0) }?.pos }

/** Opens a crafting table nearby, or puts down a carried one and returns where. */
private fun openTable(job: Job): BlockPos? {
    val near = nearTable()
    if (near != null && (Body.body { p -> p.isWithinBlockInteractionRange(near, -0.3) } || Body.walk(near.cell(), 3.0, NavOptions(dig = false)) == "reached")) {
        Body.open(near)
        return null
    }
    if (!Body.hold(TABLE)) throw JobFailed("this needs a crafting table: craft one first, or go near one")
    val feet = Body.body { Navigator.feet(it) }
    val spot = (-2..2).flatMap { x -> (-2..2).map { z -> feet.side(x, z).block() } }.filter { it.cell() != feet }.sortedBy { it.distSqr(feet.block()) }
        .firstOrNull { Body.place(it, dev.mcpcraft.core.BlockSpec(TABLE)) == null } ?: throw JobFailed("no room for the crafting table")
    job.note("put the crafting table at ${spot.toShortString()}")
    Body.open(spot)
    return spot
}
