package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.NavOptions
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.block

fun registerNavigationTools(tools: ToolRegistry) = tools.group("navigation") {
    tool("navigate_to", STEER, "Walks to a point by itself: jumps, drops at most three blocks, swims, climbs, opens doors, and unless turned off digs through blocks and pillars up with cobblestone or dirt from the hotbar. Never steps into lava and keeps its distance where it can. Returns at once; follow navigation_status. travel_to does the same as a job that reports the end.", {
        position(); number("reachRadius", 0.0..16.0, "Stop this close.", default = 1.0); bool("sprint", default = false)
        int("timeoutSeconds", 1..1800, default = 120); bool("allowDig", default = true); bool("allowPillar", default = true)
    }) { a ->
        ClientGame.act { _, p ->
            Navigator.start(p, Navigator.Trip(a.block().cell(), a.num("reachRadius"), NavOptions(dig = a.bool("allowDig"), pillar = a.bool("allowPillar")), a.bool("sprint"), a.int("timeoutSeconds") * 20))
            Navigator.json(p)
        }
    }
    tool("navigation_status", READ, "The current or last trip: active, state (walking, reached, no_path, stuck, timeout, no_blocks, stopped), distance, steps left and current move.") {
        ClientGame.withPlayer { _, p -> Navigator.json(p) }
    }
    tool("stop_navigation", STEER, "Ends the trip and lets go of the keys.") {
        ClientGame.withPlayer { _, p -> Bot.release(); Navigator.json(p) }
    }
}
