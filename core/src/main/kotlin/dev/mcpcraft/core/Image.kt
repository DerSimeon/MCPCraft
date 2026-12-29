package dev.mcpcraft.core

import com.google.gson.JsonObject

/** A PNG with its description, returned as an MCP image block. */
class Image(val png: ByteArray, val info: JsonObject)
