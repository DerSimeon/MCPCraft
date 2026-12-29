package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.typeId
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

/** Writes down what the player does by hand while a recording runs. */
object Recorder {
    private const val MAX_STEPS = 5_000
    private val steps = mutableListOf<JsonObject>()
    private var started = 0L
    private var item: String? = null
    private var lastPos: Vec3? = null
    private var lastSlot = -1
    @Volatile var recording = false; private set

    @Synchronized
    fun start() {
        steps.clear()
        lastPos = null
        lastSlot = -1
        started = System.currentTimeMillis()
        recording = true
    }

    @Synchronized
    fun stop(): List<JsonObject> {
        recording = false
        return steps.toList()
    }

    val count: Int @Synchronized get() = steps.size

    @Synchronized
    private fun step(kind: String, vararg details: Pair<String, Any?>) {
        if (recording && steps.size < MAX_STEPS) steps += obj("atMs" to System.currentTimeMillis() - started, "kind" to kind, *details)
    }

    /** Notes a walk every few blocks, and hotbar choices. Called every tick. */
    fun tick(player: LocalPlayer) {
        if (!recording) return
        val at = player.position()
        if (lastPos == null || lastPos!!.distanceTo(at) > 3 && player.onGround()) {
            lastPos = at
            step("move", "pos" to at.json())
        }
        if (player.inventory.selectedSlot != lastSlot) {
            lastSlot = player.inventory.selectedSlot
            step("select", "slot" to lastSlot, "item" to player.mainHandItem.id)
        }
    }

    fun broke(pos: BlockPos) {
        if (recording) step("break_block", "pos" to pos.json(), "block" to Minecraft.getInstance().level?.getBlockState(pos)?.id)
    }

    /** The stack is read before use: placing the last block leaves an empty hand. */
    fun beforeUse(hand: InteractionHand, hit: BlockHitResult) {
        if (recording) item = Minecraft.getInstance().player?.getItemInHand(hand)?.takeIf { !it.isEmpty && hit.blockPos != null }?.id
    }

    fun usedOn(hand: InteractionHand, hit: BlockHitResult) =
        step("use_on_block", "pos" to hit.blockPos.json(), "face" to hit.direction.name.lowercase(), "item" to item, "hand" to hand.name.lowercase())

    fun usedItem(hand: InteractionHand) {
        if (recording) step("use_item", "item" to Minecraft.getInstance().player?.getItemInHand(hand)?.id, "hand" to hand.name.lowercase())
    }

    fun entity(kind: String, target: Entity) = step(kind, "type" to target.typeId, "uuid" to target.uuid.toString(), "pos" to target.position().json())

    fun sentChat(message: String) = step("chat", "message" to message)
}
