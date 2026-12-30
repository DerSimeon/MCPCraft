package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.BlockSpec
import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.OVERWRITE
import dev.mcpcraft.core.Effect.WRITE
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.block
import dev.mcpcraft.mod.compat.dropHeld
import dev.mcpcraft.mod.compat.swingAttack
import dev.mcpcraft.mod.compat.swingUse
import dev.mcpcraft.mod.compat.useEntity
import dev.mcpcraft.mod.level
import dev.mcpcraft.mod.localPlayer
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.mayKnow
import dev.mcpcraft.mod.onLevel
import dev.mcpcraft.mod.onServer
import dev.mcpcraft.mod.spec
import dev.mcpcraft.mod.typeId
import dev.mcpcraft.mod.uuid
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import java.util.concurrent.TimeUnit

private const val SERVER_WAIT_MS = 1_000L

/** What is at [pos] now, or null when the AI may not know. */
private fun known(pos: BlockPos, text: (BlockState) -> String): String? = onLevel(null) { level -> if (mayKnow(pos)) text(level.getBlockState(pos)) else null }

fun registerInteractTools(tools: ToolRegistry) = tools.group("interact") {
    tool("break_block", OVERWRITE, "Breaks a block in reach. survival mines it like a player and waits for the result (broken, out_of_reach, timeout, cancelled). instant breaks it at once: in creative, or with the server's help in singleplayer when enableWorldWrite is on.", {
        position(); choice("mode", "survival", "instant", default = "survival"); int("timeoutSeconds", 1..120, default = 20)
    }) { a ->
        val pos = a.block()
        if (a.str("mode") == "instant") {
            val creative = ClientGame.act { mc, p ->
                p.abilities.instabuild.also { if (it) { mc.gameMode!!.startDestroyBlock(pos, Direction.UP); p.swingAttack() } }
            }
            if (!creative) {
                McpCraft.config.requireGroup("world_write")
                onServer { s -> s.level(null).destroyBlock(pos, true, s.localPlayer()) }
            }
            val gone = waitFor(SERVER_WAIT_MS) { onLevel(null) { it.getBlockState(pos).isAir } }
            obj("result" to if (gone) "broken" else "not_broken", "block" to known(pos) { it.id })
        } else {
            val before = onLevel(null) { it.getBlockState(pos).block }
            val mining = ClientGame.act { _, p -> Bot.startMining(p, pos, a.int("timeoutSeconds") * 20) }
            var result = mining.get(a.int("timeoutSeconds") + 5L, TimeUnit.SECONDS)
            // The client predicts the break; a protected area or lag shows only on the server.
            if (result == "broken" && !waitFor(SERVER_WAIT_MS) { onLevel(null) { it.getBlockState(pos).block != before } }) result = "refused_by_server"
            obj("result" to result, "block" to known(pos) { it.id })
        }
    }

    tool("place_block", WRITE, "Clicks a face of an existing block with the held item, which places a block there. state is what is there afterwards: check its properties. place_block_at picks the click for you.", {
        position(); choice("face", "up", "down", "north", "south", "east", "west", default = "up")
    }) { a ->
        val against = a.block()
        val face = Direction.byName(a.str("face"))!!
        val (target, before) = ClientGame.act { _, p ->
            if (!p.isWithinBlockInteractionRange(against, 0.0)) fail("out_of_reach", "The block is out of reach; move closer.")
            val at = if (p.level().getBlockState(against).canBeReplaced()) against else against.relative(face)
            at to p.level().getBlockState(at)
        }
        val result = ClientGame.act { mc, p -> clickBlock(mc, p, BlockHitResult(Vec3.atCenterOf(against).relative(face, 0.5), face, against, false)) }
        val placed = waitFor(SERVER_WAIT_MS) { onLevel(null) { it.getBlockState(target) != before } }
        obj("placed" to placed, "clientResult" to name(result), "pos" to target.json(), "state" to known(target) { it.spec.toString() })
    }

    tool("place_block_at", WRITE, "Puts the held block INTO a cell with the properties you ask for (facing, half, axis, type and so on), choosing the click and view itself. Properties left out are free. Problems: OCCUPIED, NO_SUPPORT (nothing beside the cell), OUT_OF_REACH, CANNOT_PLACE, NO_CLICK_GIVES_THAT_STATE with the states reachable from here.", {
        position(); string("state", "E.g. oak_stairs[facing=east,half=bottom].", max = 256)
    }) { a -> placeAt(a.block(), BlockSpec.parse(a.str("state"))) { step -> ClientGame.act { _, p -> step(p) } } }

    tool("use_item", ACT, "Right-clicks like the use key: the entity or block under the crosshair first, else the held item by itself.") {
        ClientGame.act { mc, p ->
            Sight.requireNoRangedWeapon(p)
            val hit = mc.hitResult
            var target = "air"
            var result: InteractionResult = InteractionResult.PASS
            if (hit is EntityHitResult) {
                target = "entity"
                result = mc.gameMode!!.useEntity(p, hit)
            } else if (hit is BlockHitResult && !p.level().getBlockState(hit.blockPos).isAir) {
                target = "block"
                result = mc.gameMode!!.useItemOn(p, InteractionHand.MAIN_HAND, hit)
            }
            if (!result.consumesAction() && !p.mainHandItem.isEmpty) {
                target = "air"
                result = mc.gameMode!!.useItem(p, InteractionHand.MAIN_HAND)
            }
            if (result.consumesAction()) p.swingUse()
            obj("target" to target, "result" to name(result))
        }
    }

    tool("attack_entity", OVERWRITE, "Hits an entity in reach once. Wait for the weapon to recharge between hits.", { string("uuid") }, untrusted = true) { a ->
        val before = ClientGame.act { mc, p ->
            val e = reach(p, a.str("uuid"))
            Bot.lookAt(p, e.boundingBox.center)
            val health = (e as? LivingEntity)?.health
            mc.gameMode!!.attack(p, e)
            p.swingAttack()
            health
        }
        Thread.sleep(150) // the server answers within a few ticks
        if (McpCraft.server == null) return@tool obj("attacked" to true)
        val after = onServer { s -> s.allLevels.firstNotNullOfOrNull { it.getEntity(uuid(a.str("uuid"))) }?.let { (it as? LivingEntity)?.health to it.isAlive } }
        obj("attacked" to true, "healthBefore" to before, "health" to (after?.first ?: 0), "alive" to (after?.second == true))
    }

    tool("use_entity", ACT, "Right-clicks an entity in reach: trade, mount, feed, open an NPC's menu.", { string("uuid") }, untrusted = true) { a ->
        ClientGame.act { mc, p ->
            val e = reach(p, a.str("uuid"))
            val spot = e.boundingBox.center
            Bot.lookAt(p, spot)
            val result = mc.gameMode!!.useEntity(p, EntityHitResult(e, spot))
            if (result.consumesAction()) p.swingUse()
            obj("type" to e.typeId, "result" to name(result))
        }
    }

    tool("drop_held_item", ACT, "Drops one of the held item, or the whole stack.", { bool("wholeStack", default = false) }) { a ->
        ClientGame.act { mc, p ->
            val dropped = p.mainHandItem.id
            if (p.mainHandItem.isEmpty) badRequest("The hand is empty.")
            mc.gameMode!!.dropHeld(p, a.bool("wholeStack"))
            obj("dropped" to dropped, "left" to p.mainHandItem.count)
        }
    }
}

/** Places the held block and waits for the world to show it. [run] gets the player on the render thread. */
fun placeAt(target: BlockPos, wanted: BlockSpec, run: ((LocalPlayer) -> Any?) -> Any?): JsonObject {
    val plan = run { p -> Placement.plan(p, target, wanted).also { plan -> plan.click?.let { Bot.look(p, it.yaw, it.pitch) } } } as Placement
    val click = plan.click ?: return obj("placed" to false, "problem" to plan.problem, "reachable" to plan.reachable.take(20).takeIf { it.isNotEmpty() })
    Thread.sleep(100) // the server must learn the new view first
    val result = run { p -> clickBlock(Minecraft.getInstance(), p, click.hit) } as InteractionResult
    val matches = waitFor(SERVER_WAIT_MS) { onLevel(null) { wanted.matches(it.getBlockState(target).spec) } }
    return obj("placed" to matches, "clientResult" to name(result), "state" to onLevel(null) { it.getBlockState(target).spec.toString() })
}

private fun clickBlock(mc: Minecraft, p: LocalPlayer, hit: BlockHitResult): InteractionResult =
    mc.gameMode!!.useItemOn(p, InteractionHand.MAIN_HAND, hit).also { if (it.consumesAction()) p.swingUse() }

private fun reach(p: LocalPlayer, id: String): Entity {
    val e = p.level().getEntity(uuid(id))?.takeIf(Sight::sees) ?: notFound("No loaded entity $id.")
    if (e is Player && !Sight.pvp) Sight.noPvp("Attacking or clicking other players")
    if (e === p) badRequest("That is your own player.")
    if (!p.isWithinEntityInteractionRange(e, 0.0)) fail("out_of_reach", "The ${e.typeId} is %.1f blocks away; move closer.".format(java.util.Locale.ROOT, e.distanceTo(p)))
    return e
}

private fun name(result: InteractionResult) = if (result.consumesAction()) "success" else if (result == InteractionResult.FAIL) "fail" else "pass"
