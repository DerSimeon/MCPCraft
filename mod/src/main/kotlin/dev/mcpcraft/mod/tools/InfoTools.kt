package dev.mcpcraft.mod.tools

import com.google.gson.JsonObject
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.call
import dev.mcpcraft.mod.id
import net.minecraft.server.MinecraftServer
import java.lang.management.ManagementFactory

fun registerInfoTools(tools: ToolRegistry) = tools.group("info") {
    tool("get_status", READ, "Where the game is right now: Minecraft and mod version, side (client or dedicated_server), whether a server is running here, the world and dimension, whether the player paused the AI, and the available tool groups. Call this first.") {
        val client = McpCraft.client
        obj(
            "mod" to McpCraft.VERSION, "minecraft" to McpCraft.minecraftVersion, "loader" to McpCraft.loader.name,
            "side" to if (client != null) "client" else "dedicated_server",
            "serverRunning" to (McpCraft.server != null),
        ).apply {
            client?.status()?.entrySet()?.forEach { (k, v) -> add(k, v) }
            add("groups", dev.mcpcraft.core.json(groups(tools).filter { it.value == null }.keys))
        }
    }

    tool("list_capabilities", READ, "Every tool group with its tools and whether it can be used now, and if not, why.") {
        val reasons = groups(tools)
        obj("groups" to tools.all.filter { !it.appOnly }.groupBy { it.group }.map { (group, members) ->
            obj("group" to group, "available" to (reasons[group] == null), "reason" to reasons[group], "tools" to members.map { it.name })
        })
    }

    tool(
        "getdiagnostic", READ,
        "Performance and health of the game. Client: FPS (current, average, 1% low), frame times, FPS limit, GPU, resolution, view distance, loaded chunks and entities, ping. Server: TPS, tick times (average, 95th percentile, worst), per-dimension chunks and entities. Java: heap, garbage collection, CPU, threads, uptime. warnings names what looks wrong.",
    ) { diagnostic() }

    tool("poll_events", READ, "Recent game events, oldest first: chat, player_damage, entity_damage, player_death, entity_death, entity_spawn, player_join, player_leave, mining_finished; on a client also self_health, self_death and left_world. Pass sinceId (lastId of the previous answer) to get only new ones.", {
        int("limit", 1..500, default = 50)
        strings("types", "Only these event types.", optional = true)
        int("sinceId", 0..Int.MAX_VALUE, "Only events with a greater id.", optional = true)
    }, untrusted = true) { a ->
        McpCraft.events.recent(a.int("limit"), a.strings("types").toSet(), a.intOrNull("sinceId")?.toLong() ?: 0)
    }
}

/** Every group with the reason it cannot be used now, or null when it can. */
private fun groups(tools: ToolRegistry): Map<String, String?> = tools.all.map { it.group }.distinct().associateWith { group ->
    val switch = McpCraft.config.switchOf(group)
    when {
        switch != null && !switch.second -> "\"${switch.first}\" is false in config/mcpcraft.json"
        group in SERVER_GROUPS && McpCraft.server == null -> "needs singleplayer or a dedicated server"
        group in WORLD_GROUPS && McpCraft.client?.level == null -> "the player is not in a world"
        else -> null
    }
}

private val SERVER_GROUPS = setOf("world_write", "entity_write", "command", "players")
private val WORLD_GROUPS = setOf("player", "control", "interact", "inventory", "vision", "navigation", "recording", "agent")

private fun diagnostic(): JsonObject {
    val warnings = mutableListOf<String>()
    val server = McpCraft.server?.let { s -> runCatching { s.call { serverDiagnostic(s) } }.getOrElse { obj("error" to it.message) } }
    val client = McpCraft.client?.diagnostic()
    val java = javaDiagnostic()

    fun JsonObject.number(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asDouble
    client?.number("fps")?.let { if (it < 30 && client["windowFocused"]?.asBoolean != false) warnings += "Low FPS (${it.toInt()})." }
    client?.number("worstFrameMs")?.let { if (it > 250) warnings += "A frame took ${it.toInt()} ms: the game stuttered." }
    client?.number("pingMs")?.let { if (it > 250) warnings += "High ping (${it.toInt()} ms)." }
    server?.number("averageTickMs")?.let { if (it > (server.number("tickBudgetMs") ?: 50.0)) warnings += "The server cannot keep up: ticks take ${it.toInt()} ms on average." }
    java.number("heapUsedPercent")?.let { if (it > 90) warnings += "The heap is ${it.toInt()}% full. Give the game more memory (-Xmx) or lower the view distance." }
    java.number("gcPercentOfUptime")?.let { if (it > 5) warnings += "Garbage collection takes ${it.toInt()}% of the time." }
    return obj("client" to client, "server" to server, "java" to java, "warnings" to warnings)
}

private fun serverDiagnostic(server: MinecraftServer): JsonObject {
    val ticks = server.tickTimesNanos.filter { it > 0 }.sorted().map { it / 1e6 }
    val rate = server.tickRateManager()
    val average = if (ticks.isEmpty()) 0.0 else ticks.average()
    val budget = 1000.0 / rate.tickrate()
    return obj(
        "tps" to if (rate.isFrozen) 0.0 else minOf(rate.tickrate().toDouble(), 1000.0 / maxOf(average, 0.001)),
        "targetTps" to rate.tickrate(), "tickBudgetMs" to budget, "frozen" to rate.isFrozen, "sprinting" to rate.isSprinting,
        "averageTickMs" to average, "p95TickMs" to ticks.getOrNull(ticks.size * 95 / 100), "worstTickMs" to ticks.lastOrNull(),
        "players" to server.playerCount, "maxPlayers" to server.maxPlayers,
        "viewDistance" to server.playerList.viewDistance, "simulationDistance" to server.playerList.simulationDistance,
        "dimensions" to server.allLevels.map { level ->
            obj("id" to level.id, "players" to level.players().size, "loadedChunks" to level.chunkSource.loadedChunksCount, "entities" to level.allEntities.count())
        },
    )
}

private fun javaDiagnostic(): JsonObject {
    val runtime = ManagementFactory.getRuntimeMXBean()
    val heap = ManagementFactory.getMemoryMXBean().heapMemoryUsage
    val collectors = ManagementFactory.getGarbageCollectorMXBeans()
    val os = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
    val gcMs = collectors.sumOf { maxOf(it.collectionTime, 0) }
    fun mb(bytes: Long) = bytes / (1024 * 1024)
    fun percent(load: Double?) = load?.takeIf { it >= 0 }?.let { it * 100 }
    return obj(
        "version" to runtime.vmVersion, "vm" to runtime.vmName, "uptimeSeconds" to runtime.uptime / 1000,
        "heapUsedMb" to mb(heap.used), "heapCommittedMb" to mb(heap.committed), "heapMaxMb" to mb(heap.max), "heapUsedPercent" to 100.0 * heap.used / heap.max,
        "gcCount" to collectors.sumOf { maxOf(it.collectionCount, 0) }, "gcTimeMs" to gcMs, "gcPercentOfUptime" to 100.0 * gcMs / maxOf(runtime.uptime, 1),
        "threads" to ManagementFactory.getThreadMXBean().threadCount, "processors" to Runtime.getRuntime().availableProcessors(),
        "gameCpuPercent" to percent(os?.processCpuLoad), "systemCpuPercent" to percent(os?.cpuLoad),
        "systemMemoryFreeMb" to os?.freeMemorySize?.let(::mb), "systemMemoryMb" to os?.totalMemorySize?.let(::mb),
        "os" to "${System.getProperty("os.name")} ${System.getProperty("os.arch")}",
    )
}
