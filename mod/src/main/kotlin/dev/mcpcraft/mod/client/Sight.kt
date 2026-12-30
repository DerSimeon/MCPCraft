package dev.mcpcraft.mod.client

import dev.mcpcraft.core.fail
import dev.mcpcraft.mod.id
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * What the AI may know and do on someone else's server. A client also receives the blocks and mobs behind
 * walls; using them would be X-ray, so only what the player could see counts, and fighting players is off,
 * unless that server allows more. It does so with block tags, which every server sends to its clients:
 * a data pack is enough, so this works without the mod, also on Paper and vanilla servers.
 */
object Sight {
    private val BLOCKS = tag("allow_hidden_blocks")
    private val ENTITIES = tag("allow_hidden_entities")
    private val PVP = tag("allow_pvp")
    /** Items that hurt or push someone from afar. */
    private val RANGED = Regex(":(bow|crossbow|trident|snowball|(blue_|brown_)?egg|(splash|lingering)_potion|wind_charge|fishing_rod)$|_spear$")
    private const val RANGE = 64.0
    /** Middle and corners of a block face, a little inside its edges. */
    private val POINTS = listOf(0.0 to 0.0, 0.45 to 0.45, 0.45 to -0.45, -0.45 to 0.45, -0.45 to -0.45)

    /** Whether every loaded block may be known. */
    val unlimited: Boolean get() = allows(BLOCKS)
    val allEntities: Boolean get() = allows(ENTITIES)
    val pvp: Boolean get() = allows(PVP)

    private fun tag(name: String) = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("mcpcraft", name))

    /** Any block in the tag is a yes. */
    private fun allows(tag: TagKey<Block>) = Minecraft.getInstance().singleplayerServer != null || BuiltInRegistries.BLOCK.getTagOrEmpty(tag).any()

    /** Whether the player could see [entity] by turning their head, or may know it anyway. Render thread only. */
    fun sees(entity: Entity): Boolean {
        if (allEntities) return true
        val player = Minecraft.getInstance().player ?: return false
        return entity === player || !entity.isInvisibleTo(player) && player.hasLineOfSight(entity)
    }

    /** Refuses to turn [player] so that the crosshair is on another player: that would be help with aiming. */
    fun requireNoAim(player: LocalPlayer, direction: Vec3) {
        if (pvp) return
        val eye = player.eyePosition
        val end = eye.add(direction.normalize().scale(RANGE))
        if (player.level().players().any { it !== player && sees(it) && it.boundingBox.inflate(0.3).clip(eye, end).isPresent }) noPvp("Looking straight at another player")
    }

    fun requireNoRangedWeapon(player: LocalPlayer) {
        if (!pvp && listOf(player.mainHandItem, player.offhandItem).any { RANGED.containsMatchIn(it.id) }) noPvp("Using bows, spears and things to throw")
    }

    fun noPvp(what: String): Nothing = fail("pvp_not_allowed", "$what is off for the AI here: this server does not allow it to fight players.")

    /** Whether the player could see something at [pos] by turning their head, or may know it anyway. Render thread only. */
    fun sees(pos: BlockPos): Boolean {
        if (unlimited) return true
        val player = Minecraft.getInstance().player ?: return false
        val level = player.level()
        val eye = player.eyePosition
        val center = Vec3.atCenterOf(pos)
        if (eye.distanceTo(center) > RANGE) return false
        if (BlockPos.containing(eye) == pos) return true
        return Direction.entries.any { face ->
            val normal = Vec3(face.stepX.toDouble(), face.stepY.toDouble(), face.stepZ.toDouble())
            // Turned away, or covered: no ray needed.
            if (eye.subtract(center).dot(normal) <= 0.5 || level.getBlockState(pos.relative(face)).isSolidRender) return@any false
            POINTS.any { (a, b) ->
                val point = center.add(normal.scale(0.49)).add(
                    when (face.axis) {
                        Direction.Axis.X -> Vec3(0.0, a, b)
                        Direction.Axis.Y -> Vec3(a, 0.0, b)
                        else -> Vec3(a, b, 0.0)
                    },
                )
                val hit = level.clip(ClipContext(eye, point, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
                hit.type == HitResult.Type.MISS || hit.blockPos == pos
            }
        }
    }
}
