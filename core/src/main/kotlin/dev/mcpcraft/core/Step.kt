package dev.mcpcraft.core

/** Feet end up in [pos]; the cells in [dig] are cleared first, top one first. */
data class Step(val pos: Cell, val move: Move, val dig: List<Cell>)
