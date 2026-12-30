package dev.mcpcraft.mod.client

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.tags.TagKey
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * Which blocks the AI may know about. A client also receives the blocks inside walls and mountains; on
 * someone else's server using them would be X-ray, so there only what the player could see counts,
 * unless that server allows more. It does so with a block tag, which every server sends to its clients:
 * a data pack is enough, so this works without the mod, also on Paper and vanilla servers.
 */
object Sight {
    /** Any block in it is a yes. */
    private val ALLOWED = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("mcpcraft", "allow_hidden_blocks"))
    private const val RANGE = 64.0
    /** Middle and corners of a block face, a little inside its edges. */
    private val POINTS = listOf(0.0 to 0.0, 0.45 to 0.45, 0.45 to -0.45, -0.45 to 0.45, -0.45 to -0.45)

    val unlimited: Boolean get() = Minecraft.getInstance().singleplayerServer != null || BuiltInRegistries.BLOCK.getTagOrEmpty(ALLOWED).any()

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
