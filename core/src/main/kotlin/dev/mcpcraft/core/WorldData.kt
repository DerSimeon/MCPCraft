package dev.mcpcraft.core

internal class WorldData(
    var nextId: Int = 1,
    var memories: MutableList<Memory> = mutableListOf(),
    var goals: MutableList<Goal> = mutableListOf(),
    /** By "dimension x z". */
    var chunks: MutableMap<String, ChunkNote> = mutableMapOf(),
    var plans: MutableMap<String, BuildPlan> = mutableMapOf(),
    var skills: MutableMap<String, Skill> = sortedMapOf(),
    /** Frontier chunks that could not be reached. */
    var unreachable: MutableSet<String> = mutableSetOf(),
)
