package dev.mcpcraft.core

/**
 * What the walker needs to know about one block.
 *
 * @param breakTicks time to dig it with the best hotbar tool, or null when it must not be dug
 * @param falls sand, gravel and the like
 * @param replaceable a block can be placed into it
 */
data class NavBlock(val kind: Ground, val breakTicks: Double? = null, val falls: Boolean = false, val replaceable: Boolean = false) {
    val passable get() = kind == Ground.OPEN || kind == Ground.WATER || kind == Ground.CLIMB || kind == Ground.DOOR
    /** Fences and walls are too tall to step on, but they do hold a player who drops onto them. */
    val ground get() = kind == Ground.SOLID
}
