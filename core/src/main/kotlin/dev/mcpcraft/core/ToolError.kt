package dev.mcpcraft.core

/** A failure the model can act on. [code] is stable, the message explains what to do. */
class ToolError(val code: String, message: String) : Exception(message)
