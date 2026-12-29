package dev.mcpcraft.core

import kotlin.math.sqrt

data class Place(var dim: String = "minecraft:overworld", var x: Double = 0.0, var y: Double = 0.0, var z: Double = 0.0) {
    fun distance(o: Place): Double = if (dim != o.dim) Double.MAX_VALUE else sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y) + (z - o.z) * (z - o.z))
    fun text() = "${Math.floor(x).toInt()} ${Math.floor(y).toInt()} ${Math.floor(z).toInt()}"
}
