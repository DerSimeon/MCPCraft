package dev.mcpcraft.core

/**
 * Expands [item] into steps, using up [inventory] first. Each ingredient takes what is in stock, else
 * what can be crafted, else is reported missing. An item already being made is never its own ingredient,
 * which stops loops like ingot, block, ingot.
 */
fun planCraft(item: String, count: Int, inventory: Map<String, Int>, recipes: (String) -> List<Recipe>): CraftPlan {
    val memo = HashMap<String, List<Recipe>>()
    fun of(id: String) = memo.getOrPut(id) { recipes(id) }

    class Attempt(val stock: HashMap<String, Int>, val steps: MutableList<CraftStep>, val missing: HashMap<String, Int>)

    fun make(id: String, amount: Int, making: Set<String>, state: Attempt): Attempt {
        val options = of(id).filter { r -> r.ingredients.isNotEmpty() && r.ingredients.none { alts -> alts.all { it in making || it == id } } }
        var best: Attempt? = null
        // ponytail: greedy per ingredient over the first few recipes, enough for real recipe graphs.
        for (recipe in if (making.size < MAX_DEPTH) options.sortedBy { if (it.type == "crafting") 0 else 1 }.take(6) else emptyList()) {
            var attempt = Attempt(HashMap(state.stock), state.steps.toMutableList(), HashMap(state.missing))
            val times = (amount + recipe.count - 1) / recipe.count
            val uses = LinkedHashMap<String, Int>()
            for ((alternatives, slots) in recipe.ingredients.groupingBy { it }.eachCount()) {
                var need = slots * times
                for (alt in alternatives.sortedByDescending { attempt.stock[it] ?: 0 }) {
                    val take = minOf(need, attempt.stock[alt] ?: 0)
                    if (take == 0) continue
                    attempt.stock.merge(alt, -take, Int::plus)
                    uses.merge(alt, take, Int::plus)
                    need -= take
                }
                if (need == 0) continue
                // Prefer an alternative that leads back to something in stock, e.g. the planks of the logs at hand.
                val usable = alternatives.filter { it !in making && it != id }.ifEmpty { alternatives }
                val alt = usable.find { a -> of(a).any { r -> r.ingredients.any { s -> s.any { (attempt.stock[it] ?: 0) > 0 } } } } ?: usable.first()
                attempt = make(alt, need, making + id, attempt)
                attempt.stock.merge(alt, -need, Int::plus)
                uses.merge(alt, need, Int::plus)
            }
            attempt.steps += CraftStep(recipe, times, uses)
            attempt.stock.merge(id, times * recipe.count, Int::plus)
            if (best == null || attempt.missing.values.sum() < best.missing.values.sum()) best = attempt
            if (best.missing.size == state.missing.size) break
        }
        if (best != null) return best
        return state.apply {
            missing.merge(id, amount, Int::plus)
            stock.merge(id, amount, Int::plus)
        }
    }

    // The wanted item itself is made new even when some are in the inventory.
    val start = Attempt(HashMap(inventory).apply { remove(item) }, mutableListOf(), HashMap())
    val done = make(item, count, emptySet(), start)
    return CraftPlan(item, count, done.steps, done.missing)
}

private const val MAX_DEPTH = 8
