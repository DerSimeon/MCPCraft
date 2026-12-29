package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Recipe
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.call
import dev.mcpcraft.mod.id
import net.minecraft.util.context.ContextMap
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay
import net.minecraft.world.item.crafting.display.RecipeDisplay
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay
import net.minecraft.world.item.crafting.display.SlotDisplay
import net.minecraft.world.item.crafting.display.SlotDisplayContext
import net.minecraft.world.item.crafting.display.SmithingRecipeDisplay
import net.minecraft.world.item.crafting.display.StonecutterRecipeDisplay

/** Recipes from the recipe book, and in singleplayer the locked ones from the server. */
object Recipes {
    private const val MAX_ALTERNATIVES = 24

    fun of(item: String, knownOnly: Boolean): List<Recipe> {
        val known = ClientGame.withPlayer { _, p ->
            val context = SlotDisplayContext.fromLevel(p.level())
            p.recipeBook.collections.flatMap { it.recipes }.distinctBy { it.id() }.mapNotNull { read(it.display(), context, item, it.id().index()) }
        }
        val server = McpCraft.server
        if (knownOnly || server == null) return known
        val id = McpCraft.client?.playerId ?: return known
        return known + server.call {
            val book = server.playerList.getPlayer(id)?.recipeBook
            val context = SlotDisplayContext.fromLevel(server.overworld())
            server.recipeManager.recipes.filter { book?.contains(it.id()) != true }.flatMap { it.value().display() }.mapNotNull { read(it, context, item, null) }
        }
    }

    private fun read(display: RecipeDisplay, context: ContextMap, wanted: String, index: Int?): Recipe? {
        val result = display.result().resolveForFirstStack(context)
        if (result.isEmpty || result.id != wanted) return null
        fun slots(all: List<SlotDisplay>) = all.map { s -> s.resolveForStacks(context).filter { !it.isEmpty }.map { it.id }.distinct().take(MAX_ALTERNATIVES) }.filter { it.isNotEmpty() }
        fun recipe(type: String, inputs: List<SlotDisplay>, width: Int? = null, height: Int? = null) = Recipe(type, wanted, result.count, slots(inputs), width, height, index != null, index)
        return when (display) {
            is ShapedCraftingRecipeDisplay -> recipe("crafting", display.ingredients(), display.width(), display.height())
            is ShapelessCraftingRecipeDisplay -> recipe("crafting", display.ingredients())
            is StonecutterRecipeDisplay -> recipe("stonecutting", listOf(display.input()))
            is SmithingRecipeDisplay -> recipe("smithing", listOf(display.template(), display.base(), display.addition()))
            is FurnaceRecipeDisplay -> {
                val station = display.craftingStation().resolveForFirstStack(context).id
                recipe(if ("blast" in station) "blasting" else if ("smoker" in station) "smoking" else if ("campfire" in station) "campfire" else "smelting", listOf(display.ingredient()))
            }
            else -> null
        }
    }
}
