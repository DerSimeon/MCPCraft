package dev.mcpcraft.core

import com.google.gson.JsonObject

/** Registers tools of one capability group. */
class ToolGroup(private val registry: ToolRegistry, private val group: String) {
    fun tool(
        name: String,
        effect: Effect,
        description: String,
        params: Params.() -> Unit = {},
        openWorld: Boolean = false,
        untrusted: Boolean = false,
        appOnly: Boolean = false,
        meta: JsonObject? = null,
        run: (Args) -> Any?,
    ) = registry.add(Tool(name, group, effect, description, Params().apply(params).schema(), openWorld, untrusted, appOnly, meta, run))
}
