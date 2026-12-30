package dev.mcpcraft.mod.tools

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.mcpcraft.core.Args
import dev.mcpcraft.core.Effect.OVERWRITE
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.WRITE
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.fullId
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.block
import dev.mcpcraft.mod.compat.propertyMap
import dev.mcpcraft.mod.compat.scoreboardTags
import dev.mcpcraft.mod.compat.timeOfDay
import dev.mcpcraft.mod.entity
import dev.mcpcraft.mod.equipmentJson
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.level
import dev.mcpcraft.mod.localPlayer
import dev.mcpcraft.mod.mayKnow
import dev.mcpcraft.mod.onLevel
import dev.mcpcraft.mod.onServer
import dev.mcpcraft.mod.run
import dev.mcpcraft.mod.spec
import dev.mcpcraft.mod.typeId
import dev.mcpcraft.mod.uuid
import dev.mcpcraft.mod.vec
import net.minecraft.commands.arguments.blocks.BlockStateParser
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import kotlin.math.abs

private const val MAX_REGION = 16_777_216L
private const val FIND_BUDGET = 250_000

/** The same decimals in every language, never in scientific notation. */
internal fun plain(n: Double): String = java.math.BigDecimal(n).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

fun registerWorldTools(tools: ToolRegistry) {
    tools.group("world_read") {
        tool("get_block", READ, "The block at a position: id, properties, whether it is air, solid or fluid, light and hardness. The chunk must be loaded.", { position(); dimension() }) { a ->
            onLevel(a.strOrNull("dimension")) { level ->
                val pos = a.block()
                level.requireLoaded(pos)
                if (!mayKnow(pos)) fail("hidden", "The player cannot see that block from here, and this server does not allow the AI to know hidden blocks.")
                val state = level.getBlockState(pos)
                obj(
                    "pos" to pos.json(), "dimension" to level.id, "id" to state.id, "properties" to state.propertyMap(),
                    "air" to state.isAir, "solid" to !state.getCollisionShape(level, pos).isEmpty,
                    "fluid" to state.fluidState.takeIf { !it.isEmpty }?.let { BuiltInRegistries.FLUID.getKey(it.type).toString() },
                    "blockLight" to level.getBrightness(LightLayer.BLOCK, pos), "skyLight" to level.getBrightness(LightLayer.SKY, pos),
                    "hardness" to state.getDestroySpeed(level, pos),
                    "blockEntity" to level.getBlockEntity(pos)?.let { BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(it.type).toString() },
                )
            }
        }

        tool("get_blocks_region", READ, "All blocks in the cuboid between two corners (inclusive). Air is left out unless includeAir is set. At most 16,777,216 positions; the answer stops at maxBlocks (truncated=true). includeState adds the properties, e.g. to check that a build faces the right way.", {
            vec("from"); vec("to")
            bool("includeAir", default = false); bool("includeState", default = false)
            int("maxBlocks", 1..200_000, default = 32_768); dimension()
        }) { a ->
            onLevel(a.strOrNull("dimension")) { level ->
                val (min, max) = corners(a)
                if (volume(min, max) > MAX_REGION) badRequest("The region has ${volume(min, max)} positions; the limit is $MAX_REGION. Split it.")
                val limit = a.int("maxBlocks")
                val out = ArrayList<Any>()
                var truncated = false
                var unloaded = false
                var hidden = false
                for (pos in BlockPos.betweenClosed(min, max)) {
                    if (!level.isLoaded(pos)) { unloaded = true; continue }
                    val state = level.getBlockState(pos)
                    if (state.isAir && !a.bool("includeAir")) continue
                    if (!mayKnow(pos)) { hidden = true; continue }
                    if (out.size == limit) { truncated = true; break }
                    out += obj("x" to pos.x, "y" to pos.y, "z" to pos.z, "id" to state.id, "state" to if (a.bool("includeState")) state.spec.toString() else null)
                }
                obj("dimension" to level.id, "count" to out.size, "truncated" to truncated, "partlyUnloaded" to unloaded, "hiddenLeftOut" to hidden.takeIf { it }, "blocks" to out)
            }
        }

        tool("find_blocks", READ, "Blocks with one of the given ids in a sphere around center, nearest first. Searches outward; after 250,000 positions it stops (truncated=true, searchedRadius says how far it got). Only loaded chunks, and on someone else's server only blocks the player can see, unless it allows more.", {
            vec("center"); int("radius", 1..128)
            strings("blockIds", "E.g. [\"diamond_ore\", \"deepslate_diamond_ore\"].", size = 1..64)
            int("maxResults", 1..1024, default = 64); dimension()
        }) { a ->
            onLevel(a.strOrNull("dimension")) { level ->
                val wanted = a.strings("blockIds").map { block(it) }.toSet()
                val center = a.block("center")
                val limit = a.int("maxResults")
                val found = mutableListOf<Pair<Double, BlockPos>>()
                var budget = FIND_BUDGET
                var reached = 0
                val m = BlockPos.MutableBlockPos()
                for (r in 0..a.int("radius")) {
                    // Anything in later shells is at least this far away.
                    if (found.count { it.first < r } >= limit || budget <= 0) break
                    shell(r) { x, y, z ->
                        val d = Math.sqrt((x * x + y * y + z * z).toDouble())
                        m.set(center.x + x, center.y + y, center.z + z)
                        budget--
                        if (d <= a.int("radius") && level.isLoaded(m) && level.getBlockState(m).block in wanted && mayKnow(m)) found += d to m.immutable()
                    }
                    reached = r
                }
                obj("dimension" to level.id, "searchedRadius" to reached, "truncated" to (reached < a.int("radius")), "matches" to found.sortedBy { it.first }.take(limit).map { (d, p) ->
                    p.json().apply { addProperty("id", level.getBlockState(p).id); add("distance", dev.mcpcraft.core.json(d)) }
                })
            }
        }

        tool("get_time_and_weather", READ, "Time of day (0-24000), day number, game time and weather of a dimension.", { dimension() }) { a ->
            onLevel(a.strOrNull("dimension")) { level ->
                obj("dimension" to level.id, "timeOfDay" to Math.floorMod(level.timeOfDay(), 24_000L), "day" to level.timeOfDay() / 24_000, "gameTime" to level.gameTime, "raining" to level.isRaining, "thundering" to level.isThundering)
            }
        }

        tool("list_dimensions", READ, "All dimensions of the server and the one the player is in. On a remote server only the current one is known.") {
            if (McpCraft.server != null) onServer { s -> obj("dimensions" to s.allLevels.map { it.id }, "current" to s.localPlayer()?.level()?.id) }
            else onLevel(null) { obj("dimensions" to listOf(it.id), "current" to it.id) }
        }

        tool("raycast", READ, "The first block and entity a ray hits, as the crosshair would. Give a direction, or yaw and pitch.", {
            vec("origin", "Start, usually an eye position."); vec("direction", "Need not be normalized.", optional = true)
            number("yaw", optional = true); number("pitch", -90.0..90.0, optional = true)
            number("maxDistance", 0.1..256.0, default = 32.0)
            bool("includeFluids", default = false); bool("includeEntities", default = true); dimension()
        }, untrusted = true) { a ->
            val direction = a.childOrNull("direction")?.vec() ?: if (a.has("yaw") && a.has("pitch")) Vec3.directionFromRotation(a.num("pitch").toFloat(), a.num("yaw").toFloat()) else badRequest("Give direction, or yaw and pitch.")
            if (direction.lengthSqr() < 1e-9) badRequest("direction must not be zero.")
            onLevel(a.strOrNull("dimension")) { level ->
                val from = a.vec("origin")
                val to = from.add(direction.normalize().scale(a.num("maxDistance")))
                level.requireLoaded(BlockPos.containing(from))
                if (!mayKnow(BlockPos.containing(from))) fail("hidden", "The player cannot see the origin from here, and this server does not allow the AI to know hidden blocks.")
                val hit = level.clip(ClipContext(from, to, ClipContext.Block.OUTLINE, if (a.bool("includeFluids")) ClipContext.Fluid.ANY else ClipContext.Fluid.NONE, CollisionContext.empty()))
                val block = hit.takeIf { it.type == HitResult.Type.BLOCK && level.isLoaded(it.blockPos) }
                if (block != null && !mayKnow(block.blockPos)) fail("hidden", "The ray ends at a block the player cannot see from here.")
                val end = block?.location ?: to
                val entity = if (a.bool("includeEntities")) {
                    level.getEntities(null as Entity?, AABB(from, end).inflate(1.0)) { it.isPickable && !it.isSpectator && mayKnow(it) && !it.boundingBox.contains(from) }
                        .mapNotNull { e -> e.boundingBox.inflate(e.pickRadius.toDouble()).clip(from, end).orElse(null)?.let { e to it } }
                        .minByOrNull { it.second.distanceToSqr(from) }
                } else null
                obj(
                    "hit" to if (entity != null) "entity" else if (block != null) "block" else "none",
                    "block" to block?.let { obj("id" to level.getBlockState(it.blockPos).id, "pos" to it.blockPos.json(), "face" to it.direction.name.lowercase(), "distance" to it.location.distanceTo(from)) },
                    "entity" to entity?.let { (e, at) -> e.json().apply { add("distance", dev.mcpcraft.core.json(at.distanceTo(from))) } },
                )
            }
        }

        tool("query_entities", READ, "Entities near a point, nearest first: type, name, position, health. Without center, around the player (else the world spawn).", {
            vec("center", optional = true); number("radius", 1.0..256.0, default = 32.0)
            strings("types", "E.g. [\"zombie\", \"cow\"].", optional = true)
            bool("includePlayers", default = true); bool("onlyLiving", default = false); int("maxResults", 1..1000, default = 100); dimension()
        }, untrusted = true) { a ->
            onLevel(a.strOrNull("dimension")) { level ->
                val center = a.childOrNull("center")?.vec() ?: level.players().find { it.uuid == McpCraft.client?.playerId }?.position() ?: level.players().singleOrNull()?.position() ?: Vec3.atCenterOf(level.respawnData.pos())
                val radius = a.num("radius")
                val types = a.strings("types").map(::fullId).toSet()
                val found = level.getEntities(null as Entity?, AABB.ofSize(center, radius * 2, radius * 2, radius * 2)) { e ->
                    mayKnow(e) && e.position().distanceTo(center) <= radius && (types.isEmpty() || e.typeId in types) && (a.bool("includePlayers") || e !is Player) && (!a.bool("onlyLiving") || e is LivingEntity)
                }.sortedBy { it.position().distanceToSqr(center) }
                obj("dimension" to level.id, "center" to center.json(), "total" to found.size, "entities" to found.take(a.int("maxResults")).map { it.json(center) })
            }
        }

        tool("get_entity", READ, "One entity by UUID: position, motion, health, equipment, effects, passengers and flags.", { string("uuid") }, untrusted = true) { a ->
            val id = uuid(a.str("uuid"))
            fun details(e: Entity) = e.json().apply {
                val living = e as? LivingEntity
                val more = obj(
                    "dimension" to e.level().id, "motion" to e.deltaMovement.json(), "yaw" to e.yRot, "pitch" to e.xRot, "onGround" to e.onGround(),
                    "inWater" to e.isInWater, "customName" to e.customName?.string, "tags" to e.scoreboardTags().takeIf { it.isNotEmpty() },
                    "vehicle" to e.vehicle?.uuid?.toString(), "passengers" to e.passengers.map { it.uuid.toString() }.takeIf { it.isNotEmpty() },
                    "armor" to living?.armorValue, "equipment" to living?.equipmentJson(), "baby" to living?.isBaby,
                    "effects" to living?.activeEffects?.map(::effectJson)?.takeIf { it.isNotEmpty() }, "target" to (e as? Mob)?.target?.uuid?.toString(),
                )
                more.entrySet().forEach { (k, v) -> add(k, v) }
            }
            if (McpCraft.server != null) onServer { details(it.entity(id)) } else onLevel(null) { details(it.getEntity(id)?.takeIf(::mayKnow) ?: notFound("No loaded entity $id.")) }
        }
    }

    tools.group("world_write") {
        tool("set_block", OVERWRITE, "Replaces the block at a position. blockId takes properties, e.g. \"oak_stairs[facing=east]\"; those left out get their defaults. state is the block read back afterwards.", {
            position(); string("blockId", max = 1024); dimension()
        }) { a ->
            onServer { s ->
                val level = s.level(a.strOrNull("dimension"))
                val pos = a.block()
                level.requireLoaded(pos)
                val before = level.getBlockState(pos)
                // Block data ({...}) is left to the game's own command.
                if ('{' in a.str("blockId")) s.run("setblock ${pos.x} ${pos.y} ${pos.z} ${a.str("blockId")}", level).orFail()
                else level.setBlock(pos, level.parseState(a.str("blockId")), Block.UPDATE_ALL)
                val after = level.getBlockState(pos)
                obj("changed" to (before != after), "before" to before.spec.toString(), "state" to after.spec.toString())
            }
        }

        tool("fill_blocks", OVERWRITE, "Fills the cuboid between two corners with one block. The number of blocks is limited (maxFillVolume in the config, 32,768 by default).", {
            vec("from"); vec("to"); string("blockId", max = 256); dimension()
        }) { a ->
            onServer { s ->
                val level = s.level(a.strOrNull("dimension"))
                val (min, max) = corners(a)
                if (volume(min, max) > McpCraft.config.maxFillVolume) badRequest("The region has ${volume(min, max)} blocks; the limit is ${McpCraft.config.maxFillVolume}.")
                val state = level.parseState(a.str("blockId"))
                if (!level.hasChunksAt(min, max)) fail("not_loaded", "Part of the region is not loaded. Teleport a player closer or fill a smaller region.")
                // Changes first, neighbour updates after, so half-filled walls do not drop torches and sand.
                val changed = BlockPos.betweenClosed(min, max).filter { level.setBlock(it, state, Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE) }.map { it.immutable() }
                changed.forEach { level.updateNeighborsAt(it, state.block) }
                obj("changed" to changed.size, "volume" to volume(min, max), "state" to state.spec.toString())
            }
        }

        tool("set_time", OVERWRITE, "Sets the time of day: 0 dawn, 6000 noon, 12000 dusk, 18000 midnight.", { int("time", 0..24_000) }) { a ->
            onServer { s ->
                s.run("time set ${a.int("time")}").orFail()
                obj("timeOfDay" to Math.floorMod(s.overworld().timeOfDay(), 24_000L))
            }
        }

        tool("set_weather", OVERWRITE, "Sets the weather.", { choice("weather", "clear", "rain", "thunder"); int("durationSeconds", 1..50_000, optional = true) }) { a ->
            onServer { s -> s.run("weather ${a.str("weather")}${a.intOrNull("durationSeconds")?.let { " ${it}s" }.orEmpty()}", s.overworld()).orFail().json() }
        }
    }

    tools.group("entity_write") {
        tool("summon_entity", WRITE, "Summons an entity, optionally with SNBT data like {NoAI:1b}.", { string("type", pattern = ID); position(); string("nbt", max = 32_000, optional = true); dimension() }) { a ->
            onServer { s ->
                val level = s.level(a.strOrNull("dimension"))
                val at = a.vec()
                level.requireLoaded(BlockPos.containing(at))
                val before = McpCraft.events.recent(1)["lastId"].asLong
                val result = s.run("summon ${a.str("type")} ${plain(at.x)} ${plain(at.y)} ${plain(at.z)} ${a.strOrNull("nbt").orEmpty()}".trim(), level).orFail()
                val uuid = McpCraft.events.recent(1, setOf("entity_spawn"), before).getAsJsonArray("events").firstOrNull()?.asJsonObject?.getAsJsonObject("data")?.get("uuid")
                result.json().apply { if (uuid != null) add("uuid", uuid) }
            }
        }

        tool("remove_entity", OVERWRITE, "Removes an entity by UUID, without drops. Players cannot be removed.", { string("uuid") }) { a ->
            onServer { s ->
                val e = s.entity(uuid(a.str("uuid")))
                if (e is Player) badRequest("That is a player. Use kick_player.")
                e.discard()
                obj("removed" to e.typeId)
            }
        }
    }
}

const val ID = "^[a-z0-9_.-]+(:[a-z0-9_./-]+)?$"

fun Level.requireLoaded(pos: BlockPos) {
    if (isOutsideBuildHeight(pos)) badRequest("y=${pos.y} is outside the world ($minY to $maxY).")
    if (!isLoaded(pos)) fail("not_loaded", "The chunk at ${pos.toShortString()} is not loaded. Move a player closer.")
}

fun ServerLevel.parseState(text: String): BlockState = try {
    BlockStateParser.parseForBlock(registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), text.trim(), false).blockState()
} catch (e: CommandSyntaxException) {
    badRequest("Not a block: $text (${e.message})")
}

fun block(id: String): Block = BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.Identifier.tryParse(fullId(id)) ?: badRequest("Not a block id: $id")).orElseThrow { dev.mcpcraft.core.ToolError("not_found", "There is no block $id.") }

private fun corners(a: Args): Pair<BlockPos, BlockPos> {
    val from = a.block("from"); val to = a.block("to")
    return BlockPos(minOf(from.x, to.x), minOf(from.y, to.y), minOf(from.z, to.z)) to BlockPos(maxOf(from.x, to.x), maxOf(from.y, to.y), maxOf(from.z, to.z))
}

private fun volume(min: BlockPos, max: BlockPos) = (max.x - min.x + 1L) * (max.y - min.y + 1L) * (max.z - min.z + 1L)

/** Visits the surface of the cube with half side [r]. */
private inline fun shell(r: Int, visit: (Int, Int, Int) -> Unit) {
    for (y in -r..r) for (x in -r..r) {
        val step = if (abs(y) == r || abs(x) == r || r == 0) 1 else 2 * r
        for (z in -r..r step step) visit(x, y, z)
    }
}

fun effectJson(e: net.minecraft.world.effect.MobEffectInstance) = obj(
    "id" to e.effect.unwrapKey().map { it.identifier().toString() }.orElse("?"), "amplifier" to e.amplifier,
    "secondsLeft" to if (e.isInfiniteDuration) null else e.duration / 20, "infinite" to e.isInfiniteDuration.takeIf { it },
)
