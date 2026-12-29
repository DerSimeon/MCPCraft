package dev.mcpcraft.core

/** A resource the server offers, e.g. the dashboard page. */
class Resource(val uri: String, val name: String, val mimeType: String, val text: () -> String)
