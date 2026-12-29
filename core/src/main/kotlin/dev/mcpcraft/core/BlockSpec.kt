package dev.mcpcraft.core

/** A block with the properties that matter; properties left out may be anything. */
data class BlockSpec(val id: String, val properties: Map<String, String> = emptyMap()) {
    override fun toString() = id + if (properties.isEmpty()) "" else properties.entries.joinToString(",", "[", "]") { "${it.key}=${it.value}" }

    fun matches(actual: BlockSpec) = id == actual.id && properties.all { actual.properties[it.key] == it.value }

    /** Turned clockwise, seen from above, by [quarters] quarter turns. */
    fun rotated(quarters: Int): BlockSpec {
        if (quarters % 4 == 0 || properties.isEmpty()) return this
        fun side(s: String) = SIDES.indexOf(s).let { if (it < 0) s else SIDES[(it + quarters) % 4] }
        return copy(properties = properties.entries.associate { (key, value) ->
            side(key) to when (key) {
                "facing" -> side(value)
                "axis" -> if (quarters % 2 == 1) when (value) { "x" -> "z"; "z" -> "x"; else -> value } else value
                "rotation" -> ((value.toInt() + 4 * quarters) % 16).toString()
                "orientation" -> value.split('_').joinToString("_", transform = ::side)
                // Rails name the sides they connect. Stairs use the same key for left and right, which do not turn.
                "shape" -> if (id.endsWith("rail")) rail(value.split('_').map(::side)) else value
                else -> value
            }
        })
    }

    private fun rail(parts: List<String>): String = when {
        parts[0] == "ascending" -> parts.joinToString("_")
        parts.any { it == "north" || it == "south" } -> parts.sortedBy { if (it == "north" || it == "south") 0 else 1 }.let {
            if (it.toSet() == setOf("north", "south")) "north_south" else it.joinToString("_")
        }
        else -> "east_west"
    }

    companion object {
        private val SIDES = listOf("north", "east", "south", "west")

        /** Parses `oak_stairs[facing=north,half=top]`. */
        fun parse(text: String): BlockSpec {
            val s = text.trim().lowercase()
            val m = Regex("""([a-z0-9_.\-]+(?::[a-z0-9_./\-]+)?)(?:\[([^\[\]{}]*)])?""").matchEntire(s) ?: badRequest("Not a block: \"$text\". Write it like oak_stairs[facing=north].")
            val properties = m.groupValues[2].split(',').filter { it.isNotBlank() }.associate {
                val (k, v) = it.split('=', limit = 2).takeIf { p -> p.size == 2 } ?: badRequest("Malformed property '$it' in $text")
                k.trim() to v.trim()
            }
            return BlockSpec(fullId(m.groupValues[1]), properties)
        }
    }
}
