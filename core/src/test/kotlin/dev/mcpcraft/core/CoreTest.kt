package dev.mcpcraft.core

import com.google.gson.JsonParser

private fun parse(text: String) = JsonParser.parseString(text).asJsonObject
