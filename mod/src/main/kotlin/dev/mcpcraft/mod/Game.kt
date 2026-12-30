package dev.mcpcraft.mod

import com.google.gson.JsonObject
import dev.mcpcraft.core.Args
import dev.mcpcraft.core.BlockSpec
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.fullId
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.compat.propertyMap
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.thread.BlockableEventLoop
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs [body] on a game thread and waits for it. A body that has not begun when the time is up never
 * runs, so a call that reports "nothing was done" really did nothing.
 */
fun <T> BlockableEventLoop<*>.call(body: () -> T): T {
    if (isSameThread) return body()
    val claimed = AtomicBoolean()
    val future = CompletableFuture<T>()
    execute {
        if (claimed.compareAndSet(false, true)) {
            try {
                future.complete(body())
            } catch (e: Throwable) {
                future.completeExceptionally(e)
            }
        }
    }
    val limit = McpCraft.config.callTimeoutMs
    try {
        return future.get(limit, TimeUnit.MILLISECONDS)
    } catch (e: ExecutionException) {
        throw e.cause!!
    } catch (_: TimeoutException) {
        if (claimed.compareAndSet(false, true)) fail("not_started", "The game did not answer within $limit ms, so nothing was done. It may be loading or frozen.")
        fail("timeout", "The game started this but did not finish within $limit ms. Check the state before repeating it.")
    } catch (e: InterruptedException) {
        claimed.set(true)
        throw e
    }
}

fun <T> onServer(body: (MinecraftServer) -> T): T {
    val server = McpCraft.server ?: fail("no_server", "This needs a server: singleplayer or a dedicated server, not a client connected to someone else's.")
    return server.call { body(server) }
}

/** The server's level when there is one, else what the client has loaded. */
fun <T> onLevel(dimension: String?, body: (Level) -> T): T {
    McpCraft.server?.let { server -> return server.call { body(server.level(dimension)) } }
    val client = McpCraft.client
    val thread = client?.thread ?: fail("not_in_world", "No world is loaded.")
    return thread.call {
        val level = client.level ?: fail("not_in_world", "No world is loaded. See list_worlds and join_world.")
        if (dimension != null && fullId(dimension) != level.id) fail("not_available", "On a remote server only the current dimension (${level.id}) can be read.")
        body(level)
    }
}

/** Whether the AI may know the block at [pos]: on someone else's server only what the player can see. On [onLevel]'s thread. */
fun mayKnow(pos: BlockPos): Boolean = McpCraft.server != null || McpCraft.client?.sees(pos) != false

/** The same for an entity. */
fun mayKnow(entity: Entity): Boolean = McpCraft.server != null || McpCraft.client?.sees(entity) != false

/** The named dimension, else the local player's, else the overworld. */
fun MinecraftServer.level(dimension: String?): ServerLevel =
    if (dimension != null) allLevels.find { it.id == fullId(dimension) } ?: notFound("No dimension $dimension. There are ${allLevels.joinToString { it.id }}.")
    else localPlayer()?.level() as ServerLevel? ?: overworld()

fun MinecraftServer.localPlayer(): ServerPlayer? = McpCraft.client?.playerId?.let(playerList::getPlayer)

fun MinecraftServer.player(name: String): ServerPlayer = playerList.players.find { it.name.string.equals(name, ignoreCase = true) || it.uuid.toString() == name.lowercase() }
    ?: notFound("No player $name online. There are ${playerList.players.joinToString { it.name.string }.ifEmpty { "none" }}.")

fun uuid(text: String): UUID = try { UUID.fromString(text) } catch (_: IllegalArgumentException) { dev.mcpcraft.core.badRequest("Not a UUID: $text") }

fun MinecraftServer.entity(id: UUID): Entity = allLevels.firstNotNullOfOrNull { it.getEntity(id) } ?: notFound("No loaded entity $id.")

val ResourceKey<*>.text: String get() = identifier().toString()
val Level.id: String get() = dimension().text
val BlockState.id: String get() = BuiltInRegistries.BLOCK.getKey(block).toString()
val BlockState.spec: BlockSpec get() = BlockSpec(id, propertyMap())
val Entity.typeId: String get() = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString()
val ItemStack.id: String get() = BuiltInRegistries.ITEM.getKey(item).toString()

fun Args.vec(key: String): Vec3 = child(key).vec()
fun Args.vec() = Vec3(num("x"), num("y"), num("z"))
fun Args.block(): BlockPos = BlockPos.containing(vec())
fun Args.block(key: String): BlockPos = BlockPos.containing(vec(key))

fun Vec3.json() = obj("x" to x, "y" to y, "z" to z)
fun BlockPos.json() = obj("x" to x, "y" to y, "z" to z)

fun ItemStack.json(): JsonObject = obj(
    "id" to id, "count" to count,
    "durability" to if (isDamageableItem) maxDamage - damageValue else null, "maxDurability" to if (isDamageableItem) maxDamage else null,
    "name" to get(DataComponents.CUSTOM_NAME)?.string,
    "lore" to get(DataComponents.LORE)?.lines()?.map { it.string }?.takeIf { it.isNotEmpty() },
)

fun LivingEntity.equipmentJson() = obj(*EquipmentSlot.entries.map { it.name.lowercase() to getItemBySlot(it).takeIf { s -> !s.isEmpty }?.json() }.toTypedArray())

fun Entity.json(from: Vec3? = null): JsonObject = obj(
    "uuid" to uuid, "type" to typeId, "name" to name.string, "pos" to position().json(),
    "distance" to from?.let { position().distanceTo(it) },
    "health" to (this as? LivingEntity)?.health, "maxHealth" to (this as? LivingEntity)?.maxHealth,
    "item" to (this as? ItemEntity)?.item?.json(),
    "onFire" to isOnFire.takeIf { it }, "alive" to isAlive,
).apply { addProperty("uuid", uuid.toString()) }
