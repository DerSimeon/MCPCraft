package dev.mcpcraft.core

import kotlin.math.abs
import kotlin.math.sqrt

/** Where a point is as seen by a player: "5 ahead, 2 right, 1 up, 5.4 m". */
fun relativeTo(yaw: Double, dx: Double, dy: Double, dz: Double): String {
    val r = Math.toRadians(yaw)
    val ahead = Math.round(-Math.sin(r) * dx + Math.cos(r) * dz)
    val right = Math.round(-Math.cos(r) * dx - Math.sin(r) * dz)
    val up = Math.round(dy)
    val parts = listOfNotNull(
        if (ahead != 0L) "${abs(ahead)} ${if (ahead > 0) "ahead" else "behind"}" else null,
        if (right != 0L) "${abs(right)} ${if (right > 0) "right" else "left"}" else null,
        if (up != 0L) "${abs(up)} ${if (up > 0) "up" else "down"}" else null,
    )
    return "${parts.joinToString().ifEmpty { "right here" }} (%.1f m)".format(java.util.Locale.ROOT, sqrt(dx * dx + dy * dy + dz * dz))
}
