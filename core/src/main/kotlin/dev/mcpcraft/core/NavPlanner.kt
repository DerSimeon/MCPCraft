package dev.mcpcraft.core

import java.util.PriorityQueue
import kotlin.math.max

/**
 * A* over block cells. Costs count in blocks walked. It never enters or digs next to lava or water,
 * never digs under the player's feet, and never drops more than three blocks onto hard ground.
 */
class NavPlanner(private val options: NavOptions, private val world: (Cell) -> NavBlock) {
    private class Node(val pos: Cell, val g: Double, val f: Double, val parent: Node?, val move: Move?, val dig: List<Cell>, val pillars: Int)

    /**
     * Steps from [start] (exclusive) to a cell within [reach] of [goal], or null when there is no way.
     * With [partial], the way to the closest cell found instead, when that is a real step forward: the
     * world ends at the loaded chunks, so long trips are planned piece by piece.
     */
    fun findPath(start: Cell, goal: Cell, reach: Double, partial: Boolean = false): List<Step>? {
        val open = PriorityQueue<Node>(compareBy { it.f })
        val best = HashMap<Cell, Double>()
        open += Node(start, 0.0, start.distance(goal), null, null, emptyList(), 0)
        best[start] = 0.0
        var expanded = 0
        var closest = open.first()
        while (open.isNotEmpty() && expanded < options.maxNodes) {
            val current = open.poll()
            if (current.g > best.getValue(current.pos)) continue // a cheaper way here was found later
            expanded++
            if (current.pos.distance(goal) <= max(0.75, reach)) {
                return steps(current)
            }
            if (current.pos.distance(goal) < closest.pos.distance(goal)) closest = current
            expand(current) { pos, move, cost, dig ->
                val g = current.g + cost + if (nearLava(pos)) 6.0 else 0.0
                if (g < (best[pos] ?: Double.MAX_VALUE)) {
                    best[pos] = g
                    open += Node(pos, g, g + pos.distance(goal), current, move, dig, current.pillars + if (move == Move.PILLAR) 1 else 0)
                }
            }
        }
        return if (partial && closest.pos.distance(goal) < start.distance(goal) - 2) steps(closest) else null
    }

    private fun steps(end: Node) = generateSequence(end) { it.parent }.takeWhile { it.parent != null }
        .map { Step(it.pos, it.move!!, it.dig) }.toList().asReversed()

    private fun expand(node: Node, add: (Cell, Move, Double, List<Cell>) -> Unit) {
        val p = node.pos
        val feet = world(p)
        // The block under a pillar step is only placed when walking the path.
        val grounded = world(p.down()).ground || node.move == Move.PILLAR
        val canJump = grounded || feet.kind == Ground.WATER || feet.kind == Ground.CLIMB
        val headroom = dry(p.up(2))

        for ((dx, dz) in SIDES) {
            val h = p.side(dx, dz)
            val ahead = world(h)
            val free = ahead.passable && world(h.up()).passable
            if (canStand(h)) {
                val door = ahead.kind == Ground.DOOR || world(h.up()).kind == Ground.DOOR
                val water = ahead.kind == Ground.WATER
                val wade = water && world(h.down()).ground
                add(h, if (door) Move.DOOR else if (water && !wade) Move.SWIM else Move.WALK, if (door) 2.0 else if (wade) 1.5 else if (water) 2.5 else 1.0, emptyList())
            } else if (free && ahead.kind != Ground.WATER && world(h.up()).kind != Ground.WATER) {
                fall(h, add)
            }
            val up = h.up()
            if (!free && canJump && headroom && canStand(up)) add(up, Move.JUMP, 1.6, emptyList())

            if (!options.dig) continue
            if (!free && (grounded || feet.kind == Ground.CLIMB) && world(h.down()).ground) {
                dig(listOf(h.up(), h))?.let { (cells, cost) -> add(h, Move.DIG, 1.0 + cost, cells) }
            }
            if (grounded && ahead.ground) {
                dig(listOf(p.up(2), up.up(), up), overhead = p.up(2))?.let { (cells, cost) -> add(up, Move.DIG, 1.6 + cost, cells) }
            }
            if (grounded && world(h.down(2)).ground) {
                dig(listOf(h.up(), h, h.down()))?.let { (cells, cost) -> add(h.down(), Move.DIG, 1.3 + cost, cells) }
            }
        }

        val above = p.up()
        if (world(above).kind == Ground.CLIMB && (feet.kind == Ground.CLIMB || grounded) && canStand(above)) add(above, Move.CLIMB, 1.6, emptyList())
        if (world(p.down()).kind == Ground.CLIMB && canStand(p.down())) add(p.down(), Move.CLIMB, 1.2, emptyList())
        if (options.swim && feet.kind == Ground.WATER && world(above).kind == Ground.WATER) add(above, Move.SWIM, 1.2, emptyList())
        if (options.pillar && node.pillars < options.pillarBlocks && grounded && feet.kind == Ground.OPEN && feet.replaceable && dry(above)) {
            if (headroom) add(above, Move.PILLAR, 4.0, emptyList())
            else if (options.dig) dig(listOf(p.up(2)), overhead = p.up(2))?.let { (cells, cost) -> add(above, Move.PILLAR, 4.0 + cost, cells) }
        }
    }

    private fun fall(edge: Cell, add: (Cell, Move, Double, List<Cell>) -> Unit) {
        for (d in 1..MAX_SOFT_DROP) {
            val land = edge.down(d)
            val block = world(land)
            if (canStand(land)) {
                val soft = block.kind == Ground.WATER || block.kind == Ground.CLIMB
                if (d <= MAX_HARD_DROP || soft) add(land, Move.FALL, 1.0 + 0.3 * d, emptyList())
                return
            }
            if (!block.passable || block.kind == Ground.WATER) return
        }
    }

    private fun dry(p: Cell) = world(p).let { it.passable && it.kind != Ground.WATER }

    /** Room for feet and head, and something that holds the body. */
    fun canStand(p: Cell): Boolean {
        val feet = world(p)
        val head = world(p.up())
        if (!feet.passable || !head.passable || head.kind == Ground.WATER) return false
        val ground = world(p.down()).ground
        return ground || feet.kind == Ground.CLIMB || feet.kind == Ground.WATER && options.swim
    }

    /** Whether a planned [step] can still be taken; the world may have changed since. */
    fun holds(step: Step): Boolean = when (step.move) {
        Move.PILLAR -> dry(step.pos)
        Move.DIG -> world(step.pos.down()).ground && step.dig.none { floods(it) || world(it).kind == Ground.LAVA }
        else -> canStand(step.pos)
    }

    /**
     * The closed cells among [cells] and what clearing them costs, or null when nothing is closed or
     * one cannot be dug safely. Nothing may fall into [overhead], the cell above the player's head.
     */
    private fun dig(cells: List<Cell>, overhead: Cell? = null): Pair<List<Cell>, Double>? {
        val closed = cells.filter { !world(it).passable }
        if (closed.isEmpty() || cells.any { world(it).kind == Ground.WATER }) return null
        var cost = 0.0
        for (cell in closed) {
            val ticks = world(cell).breakTicks ?: return null
            if (floods(cell)) return null
            cost += 1.0 + ticks / TICKS_PER_BLOCK
            if (cell.up() in cells) continue
            var k = 1
            while (world(cell.up(k)).falls) {
                if (cell == overhead || k > MAX_FALLING || floods(cell.up(k))) return null
                cost += 1.0 + (world(cell.up(k)).breakTicks ?: return null) / TICKS_PER_BLOCK
                k++
            }
        }
        return closed to cost
    }

    private fun floods(p: Cell) = neighbours(p).any { world(it).kind.let { k -> k == Ground.WATER || k == Ground.LAVA } }

    private fun nearLava(p: Cell) = world(p.down()).kind == Ground.LAVA ||
        SIDES.any { (dx, dz) -> world(p.side(dx, dz)).kind == Ground.LAVA || world(p.side(dx, dz).up()).kind == Ground.LAVA }

    companion object {
        const val MAX_HARD_DROP = 3
        const val MAX_SOFT_DROP = 24
        private const val MAX_FALLING = 3
        private const val TICKS_PER_BLOCK = 4.0
        private val SIDES = listOf(0 to -1, 0 to 1, 1 to 0, -1 to 0)
        fun neighbours(p: Cell) = listOf(p.up(), p.down()) + SIDES.map { (dx, dz) -> p.side(dx, dz) }
    }
}
