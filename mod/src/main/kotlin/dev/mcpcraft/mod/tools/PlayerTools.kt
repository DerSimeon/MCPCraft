package dev.mcpcraft.mod.tools

import dev.mcpcraft.core.Args
import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.OVERWRITE
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.WRITE
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.equipmentJson
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.level
import dev.mcpcraft.mod.onServer
import dev.mcpcraft.mod.player
import dev.mcpcraft.mod.run
import dev.mcpcraft.mod.vec
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.GameType

private const val PLAYER = "Player name or UUID."

fun registerPlayerTools(tools: ToolRegistry) {
    tools.group("players") {
        tool("list_players", READ, "All online players: name, UUID, position, health, food, game mode and ping.") {
            onServer { s -> obj("players" to s.playerList.players.map(::summary)) }
        }

        tool("get_player", READ, "One online player in detail, with equipment, inventory and effects.", { string("player", PLAYER) }, untrusted = true) { a ->
            onServer { s ->
                val p = s.player(a.str("player"))
                summary(p).apply {
                    val more = obj(
                        "yaw" to p.yRot, "pitch" to p.xRot, "level" to p.experienceLevel, "equipment" to p.equipmentJson(),
                        "effects" to p.activeEffects.map(::effectJson),
                        "inventory" to p.inventory.nonEquipmentItems.withIndex().filter { !it.value.isEmpty }.map { (i, stack) -> stack.json().apply { addProperty("slot", i) } },
                    )
                    more.entrySet().forEach { (k, v) -> add(k, v) }
                }
            }
        }

        tool("teleport_player", OVERWRITE, "Teleports a player, optionally to another dimension and facing.", {
            string("player", PLAYER); position(); number("yaw", optional = true); number("pitch", -90.0..90.0, optional = true); dimension()
        }) { a ->
            onServer { s ->
                val p = s.player(a.str("player"))
                val level = a.strOrNull("dimension")?.let(s::level) ?: p.level()
                val to = a.vec()
                s.run("tp ${p.uuid} ${plain(to.x)} ${plain(to.y)} ${plain(to.z)} ${plain(a.numOrNull("yaw") ?: p.yRot.toDouble())} ${plain(a.numOrNull("pitch") ?: p.xRot.toDouble())}", level).orFail()
                summary(s.player(p.uuid.toString()))
            }
        }

        tool("set_gamemode", OVERWRITE, "Sets a player's game mode.", { string("player", PLAYER); choice("mode", "survival", "creative", "adventure", "spectator") }) { a ->
            onServer { s ->
                val p = s.player(a.str("player"))
                p.setGameMode(GameType.byName(a.str("mode")))
                obj("player" to p.name.string, "gameMode" to p.gameMode().getName())
            }
        }

        tool("give_item", WRITE, "Gives items to a player. components takes item components without the brackets, e.g. enchantments={sharpness:5}.", {
            string("player", PLAYER); string("itemId", pattern = ID); int("count", 1..6400, default = 1); string("components", max = 8_000, optional = true)
        }) { a ->
            onServer { s ->
                val components = a.strOrNull("components")?.trim()?.removeSurrounding("[", "]")?.let { "[$it]" }.orEmpty()
                s.run("give ${s.player(a.str("player")).name.string} ${a.str("itemId")}$components ${a.int("count")}").orFail().json()
            }
        }

        tool("apply_effect", WRITE, "Gives a player a status effect.", {
            string("player", PLAYER); string("effectId", pattern = ID); int("durationSeconds", 1..1_000_000, default = 30)
            int("amplifier", 0..255, "0 is level I.", default = 0); bool("showParticles", default = true)
        }) { a ->
            onServer { s -> s.run("effect give ${s.player(a.str("player")).uuid} ${a.str("effectId")} ${a.int("durationSeconds")} ${a.int("amplifier")} ${!a.bool("showParticles")}").orFail().json() }
        }

        tool("message_player", ACT, "Shows a system message to a player, or to everybody with \"@all\".", { string("player", "$PLAYER Or @all."); string("text", max = 2_000) }, openWorld = true) { a ->
            onServer { s ->
                val targets = if (a.str("player") == "@all") s.playerList.players.toList() else listOf(s.player(a.str("player")))
                targets.forEach { it.sendSystemMessage(Component.literal(a.str("text"))) }
                obj("sentTo" to targets.map { it.name.string })
            }
        }

        tool("kick_player", OVERWRITE, "Disconnects a player from a dedicated server.", { string("player", PLAYER); string("reason", max = 500, optional = true) }, openWorld = true) { a ->
            onServer { s ->
                if (!s.isDedicatedServer) fail("not_available", "Kicking needs a dedicated server.")
                val p = s.player(a.str("player"))
                p.connection.disconnect(Component.literal(a.strOrNull("reason") ?: "Kicked by an operator"))
                obj("kicked" to p.name.string)
            }
        }
    }

    tools.group("command") {
        tool("run_command", WRITE, "Runs any command as an operator, without the leading slash, and returns its output. dimension sets where it runs.", { string("command", max = 32_000); dimension() }, openWorld = true, untrusted = true) { a ->
            onServer { s -> s.run(command(a), s.level(a.strOrNull("dimension"))).json() }
        }
    }

    tools.group("chat") {
        tool("get_recent_chat", READ, "The latest chat and system messages, oldest first, each with its source (player:<name> or server).", { int("limit", 1..500, default = 50) }, untrusted = true) { a ->
            obj("messages" to McpCraft.chat.recent(a.int("limit")).getAsJsonArray("events").map { it.asJsonObject.run { getAsJsonObject("data").also { d -> d.add("time", get("time")) } } })
        }
        if (McpCraft.client == null) {
            tool("send_chat", WRITE, "Broadcasts a message to everybody on this server.", { string("message", max = 2_000) }, openWorld = true) { a ->
                onServer { s ->
                    s.playerList.broadcastSystemMessage(Component.literal("[AI] ${a.str("message")}"), false)
                    obj("sent" to true)
                }
            }
        }
    }
}

private fun command(a: Args) = a.str("command").trim().removePrefix("/").ifEmpty { badRequest("The command is empty.") }

private fun summary(p: ServerPlayer) = obj(
    "name" to p.name.string, "uuid" to p.uuid.toString(), "pos" to p.position().json(), "dimension" to p.level().id,
    "health" to p.health, "food" to p.foodData.foodLevel, "gameMode" to p.gameMode().getName(), "pingMs" to p.connection.latency(),
)
