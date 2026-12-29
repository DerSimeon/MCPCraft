package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.Supervisor
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.compat.openScreen
import dev.mcpcraft.mod.json
import net.minecraft.client.multiplayer.ClientLevel

fun registerSupervisedClientTools(tools: ToolRegistry) = tools.group("supervised") {
    val supervisor = McpCraft.supervisor

    tool("supervised_input", STEER, "Holds one movement key for 1 to 10 ticks, then lets go. Refused while the player holds that key, a screen is open or something else moves the player. Reports the position before and after.", {
        choice("direction", "forward", "back", "left", "right"); int("ticks", 1..10, default = 4)
    }) { a ->
        supervisor.run("input", "${a.str("direction")} for ${a.int("ticks")} ticks") { grant ->
            val from = ClientGame.act { mc, p ->
                val key = InputSequence.key(mc, a.str("direction"))
                if (mc.openScreen != null) throw Supervisor.NotApplied("a screen is open")
                if (Bot.busy) throw Supervisor.NotApplied("something else moves the player")
                if (key.isDown) throw Supervisor.NotApplied("the player holds that key")
                grant.admit()
                Bot.hold(key, a.int("ticks"))
                p.position()
            }
            waitFor(a.int("ticks") * 50L + 1_000) { ClientGame.withPlayer { _, _ -> !Bot.busy } }
            val to = ClientGame.withPlayer { _, p -> p.position() }
            obj("outcome" to if (grant.stopped) "interrupted" else "applied", "from" to from.json(), "to" to to.json())
        }
    }

    tool("supervised_enter_world", ACT, "Opens a saved world listed in supervisedWorlds, from the menus. The outcome is pending until supervised_reconcile sees the player in it.", { string("worldId", "E.g. sp:Test World.") }) { a ->
        val id = a.str("worldId")
        if (!id.startsWith("sp:") || id.removePrefix("sp:") !in McpCraft.config.supervisedWorlds) fail("not_approved", "$id is not in supervisedWorlds.")
        val world = savedWorlds().find { "sp:${it.levelId}" == id } ?: notFound("No saved world $id.")
        fun settled() = onClient { mc -> if (mc.player != null && mc.level != null) (if (ClientGame.worldId == id) "applied" to null else "uncertain" to "another world is open") else if (canJoin(mc)) "not_applied" to "the world did not open" else null }
        supervisor.run("enter_world", id, ::settled) { grant ->
            onClient { mc ->
                if (!canJoin(mc)) throw Supervisor.NotApplied("a world is open or loading")
                grant.admit()
                openSaved(mc, world)
            }
            throw Supervisor.Pending("opening")
        }
    }

    tool("supervised_leave_world", ACT, "Saves and quits the singleplayer world the player is in, which worldId must name. Pending until supervised_reconcile sees the menu.", { string("worldId") }) { a ->
        val id = a.str("worldId")
        supervisor.run("leave_world", id, { onClient { mc -> if (mc.level == null && canJoin(mc)) "applied" to null else null } }) { grant ->
            onClient { mc ->
                if (ClientGame.worldId != id) throw Supervisor.NotApplied("the player is not in $id")
                if (mc.singleplayerServer == null) throw Supervisor.NotApplied("that is not a singleplayer world")
                grant.admit()
                // Leaving waits for the save, longer than a call may take, so it runs after this one.
                mc.schedule { mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE) }
            }
            throw Supervisor.Pending("saving and leaving")
        }
    }
}
