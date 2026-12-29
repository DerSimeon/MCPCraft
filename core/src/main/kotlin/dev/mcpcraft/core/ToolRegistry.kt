package dev.mcpcraft.core

import com.google.gson.JsonObject

class ToolRegistry(private val config: () -> Config) {
    private val tools = LinkedHashMap<String, Tool>()

    val all: Collection<Tool> get() = tools.values
    operator fun get(name: String): Tool? = tools[name]

    fun add(tool: Tool) {
        check(tools.put(tool.name, tool) == null) { "duplicate tool ${tool.name}" }
    }

    /** Runs a tool after checking its capability group and its arguments. */
    fun call(name: String, arguments: JsonObject): Any? {
        val tool = tools[name] ?: fail("unknown_tool", "Unknown tool: $name")
        config().requireGroup(tool.group)
        val args = Schema.validate(tool.schema, arguments, "").asJsonObject
        return tool.run(Args(args))
    }
}
