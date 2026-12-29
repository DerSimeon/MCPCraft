package dev.mcpcraft.core

class CraftPlan(val item: String, val count: Int, val steps: List<CraftStep>, val missing: Map<String, Int>) {
    fun text(): String = buildList {
        add("$count ${shortId(item)}: ${if (missing.isEmpty()) "everything is there" else "missing ${itemsText(missing)}"}")
        steps.forEachIndexed { i, s ->
            val where = if (s.recipe.type != "crafting") " (${s.recipe.type})" else if (s.recipe.needsTable) " (crafting table)" else ""
            add("${i + 1}. ${s.times * s.recipe.count} ${shortId(s.recipe.result)}$where from ${itemsText(s.uses)}${if (s.recipe.known) "" else " [recipe not unlocked]"}")
        }
    }.joinToString("\n")
}
