package dev.mcpcraft.core

import kotlin.math.sqrt

data class Cell(val x: Int, val y: Int, val z: Int) {
    fun up(n: Int = 1) = Cell(x, y + n, z)
    fun down(n: Int = 1) = Cell(x, y - n, z)
    fun side(dx: Int, dz: Int) = Cell(x + dx, y, z + dz)
    fun distance(o: Cell): Double {
        val dx = (x - o.x).toDouble(); val dy = (y - o.y).toDouble(); val dz = (z - o.z).toDouble()
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
    override fun toString() = "$x $y $z"
}
