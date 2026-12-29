package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.Resource
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.tools.currentMemory

private const val URI = "ui://mcpcraft/dashboard.html"

/** The live panel, an MCP App: chat clients that support them show it beside the conversation. */
val dashboardResource = Resource(URI, "MCPCraft dashboard", "text/html;profile=mcp-app") {
    ClientGame::class.java.getResource("/assets/mcpcraft/dashboard.html")!!.readText()
}

fun registerDashboardTools(tools: ToolRegistry) = tools.group("info") {
    tool("open_dashboard", READ, "Opens a live panel for the person you talk to: health, position, map, job and goals, with a STOP button.", meta = obj("ui" to obj("resourceUri" to URI))) { state() }
    tool("dashboard_state", READ, "Data for the dashboard.", appOnly = true) { state() }
    tool("dashboard_stop", STEER, "STOP button of the dashboard: ends jobs, scripts' movement and supervised grants, and pauses the AI.", appOnly = true) {
        onClient { ClientGame.pause(true) }
        obj("stopped" to true)
    }
}

private fun state() = onClient { mc ->
    val p = mc.player
    obj(
        "minecraft" to McpCraft.minecraftVersion, "world" to ClientGame.worldId, "fps" to mc.fps, "paused" to ClientGame.paused,
        "player" to p?.let { obj("name" to it.name.string, "pos" to it.blockPosition().json(), "health" to it.health, "maxHealth" to it.maxHealth, "food" to it.foodData.foodLevel) },
        "job" to McpCraft.jobs.last?.text(), "goals" to p?.let { currentMemory().goalTree(false) }, "map" to p?.let { currentMemory().map(it.here(), 8).first },
    )
}
