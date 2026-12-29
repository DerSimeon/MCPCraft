package dev.mcpcraft.core

/** A Sponge schematic: block states in x, z, y order. */
class Schematic(val width: Int, val height: Int, val length: Int, val blocks: List<String>) {
    init {
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE || length !in 1..MAX_SIDE) badRequest("The schematic is ${width}x${height}x$length; the limit is ${MAX_SIDE}x${MAX_SIDE}x$MAX_SIDE.")
    }

    fun toPlan(name: String, dim: String, origin: Cell, rotate: Int, keepAirEmpty: Boolean): BuildPlan {
        val keys = LinkedHashMap<String, Char>()
        val free = ('A'..'Z') + ('a'..'z') + ('0'..'9') + ('\u00a1'..'\u2fff')
        val layers = List(height) { y ->
            List(length) { z ->
                String(CharArray(width) { x ->
                    val spec = BlockSpec.parse(blocks[(y * length + z) * width + x])
                    when (spec.id) {
                        "minecraft:structure_void" -> ' '
                        "minecraft:air", "minecraft:cave_air", "minecraft:void_air" -> if (keepAirEmpty) '.' else ' '
                        else -> keys.getOrPut(pinned(spec).toString()) { free[keys.size] }
                    }
                })
            }
        }
        return BuildPlan(name, dim, origin, rotate, keys.entries.associate { it.value.toString() to it.key }, layers)
    }

    /** Drops the properties the game works out from the neighbours. */
    private fun pinned(spec: BlockSpec): BlockSpec {
        val connects = listOf("_fence", "_wall", "_pane", "iron_bars", "redstone_wire", "tripwire", "chorus_plant").any { spec.id.endsWith(it) }
        return spec.copy(properties = spec.properties.filterKeys { k ->
            !(connects && k in setOf("north", "east", "south", "west", "up")) && k !in setOf("waterlogged", "powered", "distance", "persistent", "power", "snowy") &&
                !(k == "shape" && spec.id.endsWith("_stairs"))
        })
    }

    fun write(): ByteArray {
        val palette = LinkedHashMap<String, Any>()
        val data = java.io.ByteArrayOutputStream()
        for (b in blocks) {
            var v = palette.getOrPut(b) { palette.size } as Int
            while (v and 0x7f.inv() != 0) { data.write(v and 0x7f or 0x80); v = v ushr 7 }
            data.write(v)
        }
        return Nbt.write("Schematic", mapOf(
            // Block names of the oldest supported Minecraft; newer versions upgrade them on load.
            "Version" to 2, "DataVersion" to 4671,
            "Width" to width.toShort(), "Height" to height.toShort(), "Length" to length.toShort(),
            "PaletteMax" to palette.size, "Palette" to palette, "BlockData" to data.toByteArray(), "BlockEntities" to emptyList<Any>(),
        ))
    }

    companion object {
        const val MAX_SIDE = 64

        fun of(plan: BuildPlan): Schematic {
            val w = plan.width; val h = plan.layers.size; val l = plan.depth
            return Schematic(w, h, l, List(w * h * l) { i ->
                val c = plan.layers[i / (w * l)].getOrNull(i / w % l)?.getOrNull(i % w) ?: ' '
                if (c == ' ') "minecraft:structure_void" else if (c == '.') "minecraft:air" else BlockSpec.parse(plan.palette.getValue(c.toString())).toString()
            })
        }

        /** Reads versions 1 to 3 of the format. */
        @Suppress("UNCHECKED_CAST")
        fun read(bytes: ByteArray): Schematic {
            val root = Nbt.read(bytes)
            val s = root["Schematic"] as? Map<String, Any> ?: root // version 3 adds a level
            val blocks = s["Blocks"] as? Map<String, Any> ?: s
            fun side(k: String) = (s[k] as? Number)?.toInt()?.and(0xffff) ?: badRequest("Not a Sponge schematic: no $k.")
            val palette = (blocks["Palette"] as? Map<String, Any>)?.entries?.associate { (it.value as Number).toInt() to it.key } ?: badRequest("Not a Sponge schematic: no Palette.")
            val data = (blocks["BlockData"] ?: blocks["Data"]) as? ByteArray ?: badRequest("Not a Sponge schematic: no block data.")
            val w = side("Width"); val h = side("Height"); val l = side("Length")
            Schematic(w, h, l, emptyList()) // checks the size before anything is allocated for it
            var i = 0
            val states = List(w * h * l) {
                var v = 0; var shift = 0
                do {
                    val b = data.getOrNull(i++)?.toInt() ?: badRequest("The schematic's block data ends early.")
                    v = v or (b and 0x7f shl shift); shift += 7
                } while (b and 0x80 != 0 && shift < 35)
                palette[v] ?: badRequest("The schematic uses block $v, which its palette does not name.")
            }
            return Schematic(w, h, l, states)
        }
    }
}
