package dev.mcpcraft.core

/** One recipe as the game shows it: accepted item ids for every filled slot. */
class Recipe(
    val type: String, val result: String, val count: Int, val ingredients: List<List<String>>,
    val width: Int? = null, val height: Int? = null, val known: Boolean = true,
    /** Recipe-book index, when the recipe book can place it. */
    val display: Int? = null,
) {
    val needsTable get() = type == "crafting" && if (width != null && height != null) width > 2 || height > 2 else ingredients.size > 4
}
