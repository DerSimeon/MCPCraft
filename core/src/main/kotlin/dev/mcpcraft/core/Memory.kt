package dev.mcpcraft.core

// Plain classes with defaults, because Gson fills them in.
class Memory(
    var id: Int = 0, var kind: String = "note", var title: String = "", var body: String = "",
    var tags: List<String> = emptyList(), var pos: Place? = null, var importance: Double = 0.5,
    var status: String = "valid", var created: Long = 0, var seen: Long = 0,
    /** Block id expected at [pos]; set for places found by scanning. */
    var block: String? = null,
    /** What a container held when it was open last. */
    var items: Map<String, Int>? = null,
)

fun fullId(id: String) = if (':' in id) id.lowercase() else "minecraft:${id.lowercase()}"

fun shortId(id: String) = id.removePrefix("minecraft:")

fun itemsText(items: Map<String, Int>, limit: Int = 40): String {
    val sorted = items.entries.sortedByDescending { it.value }
    return sorted.take(limit).joinToString { "${it.value} ${shortId(it.key)}" } + if (sorted.size > limit) ", +${sorted.size - limit} more" else ""
}
