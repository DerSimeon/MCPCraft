package dev.mcpcraft.core

/**
 * A structure as text: layers bottom-up, rows north to south, columns west to east. A space is "any
 * block", a dot "must stay empty", other characters are looked up in the palette.
 */
class BuildPlan(
    var name: String = "", var dim: String = "", var origin: Cell = Cell(0, 0, 0), var rotate: Int = 0,
    var palette: Map<String, String> = emptyMap(), var layers: List<List<String>> = emptyList(), var spots: List<Spot> = emptyList(),
) {
    val width get() = layers.maxOfOrNull { l -> l.maxOfOrNull { it.length } ?: 0 } ?: 0
    val depth get() = layers.maxOfOrNull { it.size } ?: 0

    private fun toWorld(x: Int, y: Int, z: Int): Cell {
        val (rx, rz) = when (rotate / 90 % 4) {
            1 -> depth - 1 - z to x
            2 -> width - 1 - x to depth - 1 - z
            3 -> z to width - 1 - x
            else -> x to z
        }
        return Cell(origin.x + rx, origin.y + y, origin.z + rz)
    }

    /** What belongs in each checked cell; null means empty. */
    fun cells(): Map<Cell, BlockSpec?> {
        for (key in palette.keys) if (key.length != 1 || key == " " || key == ".") badRequest("Palette keys are single characters other than space and dot; \"$key\" is not.")
        val specs = palette.mapValues { BlockSpec.parse(it.value).rotated(rotate / 90) }
        val out = LinkedHashMap<Cell, BlockSpec?>()
        layers.forEachIndexed { y, rows ->
            rows.forEachIndexed { z, row ->
                row.forEachIndexed { x, c ->
                    when (c) {
                        ' ' -> {}
                        '.' -> out[toWorld(x, y, z)] = null
                        else -> {
                            val spec = specs[c.toString()] ?: badRequest("Layer $y uses '$c', which is not in the palette.")
                            out[toWorld(x, y, z)] = spec.takeIf { it.id != "minecraft:air" }
                        }
                    }
                }
            }
        }
        return out
    }

    fun worldSpots(): List<Pair<String, Cell>> = spots.map { it.name to toWorld(it.x, it.y, it.z) }

    fun warnings(cells: Map<Cell, BlockSpec?> = cells()): List<String> = buildList {
        for ((cell, spec) in cells) {
            if (spec == null) continue
            val name = shortId(spec.id)
            fun needs(vararg keys: String) = keys.filter { it !in spec.properties }.let { if (it.isNotEmpty()) add("$name at $cell: ${it.joinToString()} not given, so any is accepted") }
            when {
                name.endsWith("_stairs") -> needs("facing", "half")
                name.endsWith("_door") -> {
                    needs("facing", "half")
                    if (spec.properties["half"] == "lower" && cells[cell.up()]?.id != spec.id) add("$name at $cell: the upper half is missing above it")
                    offset(spec.properties["facing"])?.let { (dx, dz) ->
                        for (side in listOf(cell.side(dx, dz), cell.side(-dx, -dz))) if (cells[side] != null) add("$name at $cell: blocked by ${shortId(cells.getValue(side)!!.id)} at $side")
                    }
                }
                name.endsWith("_bed") -> needs("facing", "part")
                name.endsWith("wall_torch") -> {
                    needs("facing")
                    offset(spec.properties["facing"])?.let { (dx, dz) -> cell.side(-dx, -dz).let { if (it in cells && cells[it] == null) add("$name at $cell: nothing to hang on at $it") } }
                }
                name.endsWith("torch") -> if (cell.down() in cells && cells[cell.down()] == null) add("$name at $cell: nothing below it")
            }
        }
    }.let { if (it.size > 20) it.take(20) + "+${it.size - 20} more" else it }

    fun summary(inventory: Map<String, Int>): String {
        val cells = cells()
        val need = materials(cells.values.filterNotNull())
        val missing = need.mapValues { (id, n) -> n - (inventory[id] ?: 0) }.filterValues { it > 0 }
        return buildList {
            add("plan $name: $width x ${layers.size} x $depth (width x height x depth), lowest north-west corner $origin, turned $rotate, ${cells.count { it.value != null }} blocks, ${cells.count { it.value == null }} cells kept empty")
            add("materials: ${itemsText(need).ifEmpty { "none" }}")
            add(if (missing.isEmpty()) "the inventory holds everything" else "missing: ${itemsText(missing)}")
            worldSpots().forEach { (n, c) -> add("spot $n: $c") }
            warnings(cells).forEach { add("warning: $it") }
        }.joinToString("\n")
    }

    companion object {
        fun offset(facing: String?): Pair<Int, Int>? = when (facing) {
            "north" -> 0 to -1; "south" -> 0 to 1; "east" -> 1 to 0; "west" -> -1 to 0; else -> null
        }

        /** Items needed; doors and beds take two cells but one item, a double slab two. */
        fun materials(blocks: Collection<BlockSpec>): Map<String, Int> {
            val out = sortedMapOf<String, Int>()
            for (b in blocks) {
                if (b.id.endsWith("_door") && b.properties["half"] == "upper" || b.id.endsWith("_bed") && b.properties["part"] == "head") continue
                out.merge(itemOf(b.id), if (b.properties["type"] == "double") 2 else 1, Int::plus)
            }
            return out
        }

        /** The item that places a block, where the names differ. */
        fun itemOf(block: String): String = when (val name = shortId(block)) {
            "wall_torch" -> "minecraft:torch"
            "redstone_wire" -> "minecraft:redstone"
            "tripwire" -> "minecraft:string"
            "water" -> "minecraft:water_bucket"
            "lava" -> "minecraft:lava_bucket"
            "wheat" -> "minecraft:wheat_seeds"
            "carrots" -> "minecraft:carrot"
            "potatoes" -> "minecraft:potato"
            else -> if ("_wall_" in name) fullId(name.replace("_wall_", "_")) else block
        }
    }
}
