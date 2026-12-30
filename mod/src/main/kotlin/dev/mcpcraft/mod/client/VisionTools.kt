package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Image
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.obj
import dev.mcpcraft.core.relativeTo
import dev.mcpcraft.mod.compat.frameBuffer
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.json
import dev.mcpcraft.mod.typeId
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.imageio.ImageIO

private class Mark(val entity: Entity, val x: Double, val y: Double)

fun registerVisionTools(tools: ToolRegistry) = tools.group("vision") {
    tool("screenshot", READ, "What the player sees, as an image. With marks, mobs and players in view carry numbers and a legend gives each one's uuid, type and distance, for attack_entity or use_entity.", {
        bool("marks", default = false); int("maxWidth", 160..3840, "Larger pictures are scaled down.", default = 1280)
    }, untrusted = true) { a ->
        val pixels = CompletableFuture<BufferedImage>()
        val marks = ClientGame.withPlayer { mc, p ->
            Screenshot.takeScreenshot(mc.frameBuffer) { image ->
                image.use {
                    val copy = BufferedImage(it.width, it.height, BufferedImage.TYPE_INT_RGB)
                    copy.setRGB(0, 0, it.width, it.height, it.pixels, 0, it.width)
                    pixels.complete(copy)
                }
            }
            if (a.bool("marks")) marks(mc, p) else emptyList()
        }
        val full = try {
            pixels.get(10, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            fail("no_frame", "The game drew no frame. Its window may be minimized.")
        }
        val scale = minOf(1.0, a.int("maxWidth").toDouble() / full.width)
        val out = draw(full, (full.width * scale).toInt(), (full.height * scale).toInt(), marks)
        val png = ByteArrayOutputStream().also { ImageIO.write(out, "png", it) }.toByteArray()
        val legend = ClientGame.withPlayer { _, p -> marks.mapIndexed { i, m -> obj("mark" to i + 1, "uuid" to m.entity.uuid.toString(), "type" to m.entity.typeId, "name" to m.entity.name.string, "distance" to m.entity.distanceTo(p)) } }
        Image(png, obj("width" to out.width, "height" to out.height, "marks" to if (a.bool("marks")) legend else null))
    }

    tool("describe_scene", READ, "What is in view, as text: the crosshair target, a grid of rays over the field of view with the block each hits, and the visible entities. Cheaper than a screenshot.", {
        number("maxDistance", 1.0..128.0, default = 48.0); int("rayColumns", 1..33, default = 9); int("rayRows", 1..33, default = 5)
    }, untrusted = true) { a ->
        ClientGame.withPlayer { mc, p ->
            val fov = mc.options.fov().get().toDouble()
            val wide = Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(fov / 2)) * mc.window.width / maxOf(mc.window.height, 1)))
            fun spread(i: Int, n: Int, angle: Double) = if (n == 1) 0.0 else angle * (i.toDouble() / (n - 1) - 0.5)
            val rows = (0 until a.int("rayRows")).map { row ->
                (0 until a.int("rayColumns")).map { column ->
                    val direction = Vec3.directionFromRotation((p.xRot + spread(row, a.int("rayRows"), fov)).toFloat().coerceIn(-90f, 90f), (p.yRot + spread(column, a.int("rayColumns"), wide)).toFloat())
                    val hit = p.level().clip(ClipContext(p.eyePosition, p.eyePosition.add(direction.scale(a.num("maxDistance"))), ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, p))
                    if (hit.type == HitResult.Type.MISS) "-" else "${p.level().getBlockState(hit.blockPos).id.removePrefix("minecraft:")}@${hit.location.distanceTo(p.eyePosition).toInt()}"
                }
            }
            val crosshair = p.pick(a.num("maxDistance"), 1f, true)
            val entities = p.level().getEntities(p, p.boundingBox.inflate(a.num("maxDistance"))) { inView(p, it, wide) }.sortedBy { it.distanceTo(p) }
            obj(
                "pos" to p.position().json(), "yaw" to p.yRot, "pitch" to p.xRot,
                "crosshair" to (mc.crosshairPickEntity?.takeIf(Sight::sees)?.json(p.eyePosition) ?: (crosshair as? net.minecraft.world.phys.BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }?.let { obj("block" to p.level().getBlockState(it.blockPos).id, "pos" to it.blockPos.json(), "face" to it.direction.name.lowercase()) }),
                "rays" to rows, "raysNote" to "Rows top to bottom, columns left to right: block@distance, - for nothing.",
                "entities" to entities.take(30).map { e -> e.json(p.position()).apply { addProperty("where", relativeTo(p.yRot.toDouble(), e.x - p.x, e.y - p.y, e.z - p.z)) } },
            )
        }
    }
}

private fun inView(p: LocalPlayer, e: Entity, angle: Double): Boolean {
    val to = e.boundingBox.center.subtract(p.eyePosition).normalize()
    return p.lookAngle.dot(to) > Math.cos(Math.toRadians(angle / 2)) && p.hasLineOfSight(e) && Sight.sees(e)
}

private fun marks(mc: Minecraft, p: LocalPlayer): List<Mark> = p.level().getEntities(p, p.boundingBox.inflate(48.0)) { it is LivingEntity && inView(p, it, 150.0) }
    .sortedBy { it.distanceTo(p) }.take(30).mapNotNull { e ->
        // Screen coordinates run from -1 to 1, y upwards.
        val at = mc.gameRenderer.projectPointToScreen(e.boundingBox.center)
        if (at.x in -1.0..1.0 && at.y in -1.0..1.0) Mark(e, (at.x + 1) / 2, (1 - at.y) / 2) else null
    }

private fun draw(source: BufferedImage, width: Int, height: Int, marks: List<Mark>): BufferedImage {
    val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.drawImage(source, 0, 0, width, height, null)
    g.font = Font(Font.SANS_SERIF, Font.BOLD, maxOf(14, height / 40))
    marks.forEachIndexed { i, m ->
        val text = "#${i + 1}"
        val w = g.fontMetrics.stringWidth(text) + 6
        val h = g.fontMetrics.height
        val x = (m.x * width - w / 2).toInt().coerceIn(0, maxOf(0, width - w))
        val y = (m.y * height - h / 2).toInt().coerceIn(0, maxOf(0, height - h))
        g.color = Color.BLACK
        g.fillRect(x, y, w, h)
        g.color = Color.YELLOW
        g.drawString(text, x + 3, y + g.fontMetrics.ascent)
    }
    g.dispose()
    return out
}
