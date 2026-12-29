package dev.mcpcraft.core

fun fail(code: String, message: String): Nothing = throw ToolError(code, message)

fun badRequest(message: String): Nothing = fail("bad_request", message)

fun notFound(message: String): Nothing = fail("not_found", message)

fun ToolRegistry.group(name: String, body: ToolGroup.() -> Unit) = ToolGroup(this, name).body()
