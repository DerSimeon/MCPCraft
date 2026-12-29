package dev.mcpcraft.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NavTest {
    /** Rows are x, columns z; layers from y = 0. '#' stone, 'w' water, 'l' lava, 'D' door, 'H' ladder, 'B' bedrock. */
    private fun plan(options: NavOptions, start: Cell, goal: Cell, vararg layers: List<String>): List<Step>? {
        val stone = NavBlock(Ground.SOLID, breakTicks = 8.0)
        return NavPlanner(options) { c ->
            when (layers.getOrNull(c.y)?.getOrNull(c.x)?.getOrNull(c.z)) {
                '#' -> stone
                'B' -> NavBlock(Ground.SOLID)
                'w' -> NavBlock(Ground.WATER)
                'l' -> NavBlock(Ground.LAVA)
                'D' -> NavBlock(Ground.DOOR)
                'H' -> NavBlock(Ground.CLIMB)
                '.' -> NavBlock(Ground.OPEN, replaceable = true)
                else -> NavBlock(Ground.UNKNOWN)
            }
        }.findPath(start, goal, 0.0)
    }

    private val walkOnly = NavOptions(dig = false, pillar = false)

    @Test fun `walks around walls and through doors`() {
        val path = plan(walkOnly, Cell(0, 1, 0), Cell(0, 1, 2), listOf("###", "###"), listOf(".#.", "..."), listOf(".#.", "..."), listOf("...", "..."))!!
        assertEquals(listOf(Cell(1, 1, 0), Cell(1, 1, 1), Cell(1, 1, 2), Cell(0, 1, 2)), path.map { it.pos })
        val door = plan(walkOnly, Cell(0, 1, 0), Cell(0, 1, 2), listOf("###"), listOf(".D."), listOf(".D."), listOf("..."))!!
        assertEquals(Move.DOOR, door[0].move)
    }

    @Test fun `digs only when allowed and never bedrock or beside lava`() {
        val floor = listOf("###")
        val wall = listOf(".#.")
        val air = listOf("...")
        assertNull(plan(walkOnly, Cell(0, 1, 0), Cell(0, 1, 2), floor, wall, wall, wall, air))
        val dug = plan(NavOptions(pillar = false), Cell(0, 1, 0), Cell(0, 1, 2), floor, wall, wall, wall, air)!!
        assertEquals(listOf(Cell(0, 2, 1), Cell(0, 1, 1)), dug[0].dig)
        val rock = listOf(".B.")
        assertNull(plan(NavOptions(pillar = false), Cell(0, 1, 0), Cell(0, 1, 2), floor, rock, rock, rock, air))
        assertNull(plan(NavOptions(pillar = false), Cell(0, 1, 0), Cell(0, 1, 2), listOf("###", "###"), listOf(".#.", "#l#"), listOf(".#.", "#l#"), listOf(".#.", "#l#"), listOf("...", "BBB")))
    }

    @Test fun `pillars, climbs, swims and refuses deadly drops`() {
        val shaft = arrayOf(listOf("##"), listOf(".B"), listOf(".B"), listOf(".."), listOf(".."), listOf(".."))
        assertNull(plan(NavOptions(pillarBlocks = 0), Cell(0, 1, 0), Cell(0, 3, 1), *shaft))
        assertEquals(Move.PILLAR, plan(NavOptions(pillarBlocks = 2), Cell(0, 1, 0), Cell(0, 3, 1), *shaft)!![0].move)
        val ladder = arrayOf(listOf("##"), listOf("HB"), listOf("HB"), listOf("H."), listOf(".."), listOf(".."))
        assertEquals(Move.CLIMB, plan(walkOnly, Cell(0, 1, 0), Cell(0, 3, 1), *ladder)!![0].move)
        val pool = arrayOf(listOf("####"), listOf("#ww#"), listOf("#ww#"), listOf("...."), listOf("...."), listOf("...."))
        assertTrue(plan(walkOnly, Cell(0, 3, 0), Cell(0, 3, 3), *pool)!!.any { it.move == Move.SWIM || it.pos.y == 2 })
        assertNull(plan(walkOnly.copy(swim = false), Cell(0, 3, 0), Cell(0, 3, 3), *pool))
        val cliff = arrayOf(listOf("##"), listOf("#."), listOf("#."), listOf("#."), listOf("#."), listOf(".."), listOf(".."))
        assertNull(plan(walkOnly, Cell(0, 5, 0), Cell(0, 1, 1), *cliff))
    }

    @Test fun `goes as far as it can see when asked to`() {
        val planner = NavPlanner(walkOnly) { c -> if (c.x !in 0..9 || c.z != 0) NavBlock(Ground.UNKNOWN) else if (c.y == 0) NavBlock(Ground.SOLID) else NavBlock(Ground.OPEN) }
        assertNull(planner.findPath(Cell(0, 1, 0), Cell(50, 1, 0), 0.0))
        assertEquals(Cell(9, 1, 0), planner.findPath(Cell(0, 1, 0), Cell(50, 1, 0), 0.0, partial = true)!!.last().pos)
        assertNull(planner.findPath(Cell(9, 1, 0), Cell(50, 1, 0), 0.0, partial = true))
    }

    @Test fun `notices when lava runs into a planned path`() {
        var floor = Ground.SOLID
        val planner = NavPlanner(walkOnly) { c -> NavBlock(if (c.y > 0) Ground.OPEN else if (c.x == 3) floor else Ground.SOLID) }
        val steps = planner.findPath(Cell(0, 1, 0), Cell(5, 1, 0), 0.0)!!
        assertTrue(steps.all(planner::holds))
        floor = Ground.LAVA
        assertEquals(listOf(3), steps.filterNot(planner::holds).map { it.pos.x })
    }

    @Test fun `directions are relative to the view`() {
        assertEquals("5 ahead, 2 right (5.4 m)", relativeTo(0.0, -2.0, 0.0, 5.0)) // yaw 0 looks south, west is right
        assertEquals("3 behind (3.0 m)", relativeTo(90.0, 3.0, 0.0, 0.0))
    }
}
