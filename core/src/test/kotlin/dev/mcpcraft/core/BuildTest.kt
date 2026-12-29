package dev.mcpcraft.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BuildTest {
    private val hut = BuildPlan(
        "hut", "minecraft:overworld", Cell(10, 64, 20), 0,
        mapOf("S" to "oak_stairs[facing=north,half=bottom]", "P" to "oak_planks", "L" to "oak_log[axis=x]"),
        listOf(listOf("PPL"), listOf("S. ")),
    )

    @Test fun `plans place and turn blocks`() {
        assertEquals(BlockSpec.parse("oak_stairs[facing=north,half=bottom]"), hut.cells()[Cell(10, 65, 20)])
        assertTrue(Cell(11, 65, 20) in hut.cells() && hut.cells()[Cell(11, 65, 20)] == null)
        assertFalse(Cell(12, 65, 20) in hut.cells())
        hut.rotate = 90
        assertEquals("east", hut.cells()[Cell(10, 65, 20)]!!.properties["facing"])
        assertEquals("z", hut.cells()[Cell(10, 64, 22)]!!.properties["axis"])
    }

    @Test fun `turning four times changes nothing`() {
        for (s in listOf("oak_fence[north=true,east=false]", "rail[shape=south_east]", "rail[shape=ascending_north]", "oak_sign[rotation=13]", "oak_stairs[shape=inner_left,facing=west]", "rail[shape=east_west]")) {
            val spec = BlockSpec.parse(s)
            assertEquals(spec, (1..4).fold(spec) { b, _ -> b.rotated(1) }, s)
            assertEquals(spec.rotated(3), spec.rotated(1).rotated(1).rotated(1), s)
        }
        assertEquals("south_west", BlockSpec.parse("rail[shape=south_east]").rotated(1).properties["shape"])
    }

    @Test fun `schematics survive a round trip`() {
        val read = Schematic.read(Schematic.of(hut).write())
        assertEquals(Triple(3, 2, 1), Triple(read.width, read.height, read.length))
        val plan = read.toPlan("copy", hut.dim, hut.origin, 0, keepAirEmpty = true)
        assertEquals(hut.cells(), plan.cells())
    }

    @Test fun `bad input is refused`() {
        assertThrows(ToolError::class.java) { BlockSpec.parse("chest{Items:[]}") }
        assertThrows(ToolError::class.java) { BuildPlan(layers = listOf(listOf("X"))).cells() }
        assertThrows(ToolError::class.java) { Schematic(65, 1, 1, emptyList()) }
        assertThrows(Exception::class.java) { Schematic.read("nope".toByteArray()) }
    }

    @Test fun `materials count items, not cells`() {
        val blocks = listOf("oak_door[half=lower]", "oak_door[half=upper]", "wall_torch[facing=east]", "oak_slab[type=double]", "red_wall_banner").map(BlockSpec::parse)
        assertEquals(mapOf("minecraft:oak_door" to 1, "minecraft:oak_slab" to 2, "minecraft:red_banner" to 1, "minecraft:torch" to 1), BuildPlan.materials(blocks))
    }
}
