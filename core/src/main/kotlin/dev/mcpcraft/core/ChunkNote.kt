package dev.mcpcraft.core

class ChunkNote(var x: Int = 0, var z: Int = 0, var y: Int? = null, var biome: String = "", var counts: Map<String, Int> = emptyMap(), var seen: Long = 0)
