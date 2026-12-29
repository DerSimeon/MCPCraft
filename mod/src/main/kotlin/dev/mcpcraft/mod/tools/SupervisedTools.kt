package dev.mcpcraft.mod.tools

import dev.mcpcraft.core.BlockSpec
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.Effect.WRITE
import dev.mcpcraft.core.Supervisor
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.block
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.level
import dev.mcpcraft.mod.onServer
import dev.mcpcraft.mod.run
import dev.mcpcraft.mod.spec
import net.minecraft.world.level.block.Block

/** The supervised tools that act on the server; the client adds input and entering and leaving worlds. */
fun registerSupervisedTools(tools: ToolRegistry) {
    val supervisor = McpCraft.supervisor

    // STOP works even when the rest is locked.
    tools.group("info") {
        tool("supervised_stop", STEER, "STOP for supervised actions: grants given so far admit nothing any more and held keys are released. Effects that already happened stay.") {
            supervisor.stop()
            McpCraft.client?.release()
            obj("stopped" to true)
        }
    }

    tools.group("supervised") {
        tool("supervised_status", READ, "Supervised mode: which operations can run now, the open action that must be reconciled first, recent actions, approved saves and commands, and limits.") {
            val server = if (McpCraft.server == null) "needs singleplayer or a dedicated server" else null
            val client = if (McpCraft.client == null) "needs a client" else null
            val inWorld = client ?: if (McpCraft.client?.level == null) "the player is not in a world" else null
            obj(
                "operations" to mapOf(
                    "input" to inWorld, "read_block" to server, "set_block" to server, "command" to server,
                    "enter_world" to (client ?: if (McpCraft.client?.level != null) "the player is in a world" else null), "leave_world" to inWorld,
                ).map { (name, reason) -> obj("operation" to name, "available" to (reason == null), "reason" to reason) },
                "open" to supervisor.open?.json(), "recent" to supervisor.recent(),
                "worlds" to McpCraft.config.supervisedWorlds.map { "sp:$it" }, "commands" to McpCraft.config.supervisedCommands,
                "limits" to obj("grantMs" to Supervisor.GRANT_MS, "maxInputTicks" to 10),
            )
        }

        tool("supervised_read_block", READ, "Reads one block as one supervised action.", { position(); dimension() }) { a ->
            supervisor.run("read_block", a.block().toShortString()) { grant ->
                onServer { s ->
                    val level = s.level(a.strOrNull("dimension"))
                    level.requireLoaded(a.block())
                    grant.admit()
                    obj("block" to level.getBlockState(a.block()).spec.toString())
                }
            }
        }

        tool("supervised_set_block", WRITE, "Replaces one block, only if the block there is expect right now, and reads it back. Block data ({...}) is refused.", {
            position(); dimension(); string("block", max = 256); string("expect", "Block id that must be there now, e.g. air.", max = 128)
        }) { a ->
            val pos = a.block()
            val wanted = BlockSpec.parse(a.str("block"))
            val expected = BlockSpec.parse(a.str("expect"))
            fun now() = onServer { s -> s.level(a.strOrNull("dimension")).getBlockState(pos).spec }
            supervisor.run("set_block", "$wanted at ${pos.toShortString()}", { if (wanted.matches(now())) "applied" to null else "not_applied" to "the block there is ${now()}" }) { grant ->
                onServer { s ->
                    val level = s.level(a.strOrNull("dimension"))
                    level.requireLoaded(pos)
                    val state = level.parseState(a.str("block"))
                    val before = level.getBlockState(pos)
                    if (!expected.matches(before.spec)) throw Supervisor.NotApplied("expected $expected but found ${before.spec}")
                    grant.admit()
                    level.setBlock(pos, state, Block.UPDATE_ALL)
                    obj("before" to before.spec.toString(), "block" to level.getBlockState(pos).spec.toString())
                }
            }
        }

        tool("supervised_command", WRITE, "Runs one command whose first word is approved in supervisedCommands (see supervised_status). Command data ({...}) is refused.", { string("command", max = 256) }, openWorld = true, untrusted = true) { a ->
            val command = a.str("command").trim().removePrefix("/")
            val root = command.substringBefore(' ').removePrefix("minecraft:")
            if (root !in McpCraft.config.supervisedCommands) fail("not_approved", "/$root is not in supervisedCommands (${McpCraft.config.supervisedCommands.joinToString()}).")
            if ('{' in command) badRequest("Command data ({...}) is not allowed here.")
            supervisor.run("command", command) { grant ->
                onServer { s ->
                    grant.admit()
                    val result = s.run(command)
                    result.json().apply { if (!result.success) addProperty("outcome", "not_applied") }
                }
            }
        }

        tool("supervised_reconcile", STEER, "Settles an action whose outcome is pending or uncertain by reading the game again. With acknowledge, accepts that the outcome stays unknown.", {
            string("actionId"); bool("acknowledge", default = false)
        }) { a -> supervisor.reconcile(a.str("actionId"), a.bool("acknowledge")) }
    }
}
