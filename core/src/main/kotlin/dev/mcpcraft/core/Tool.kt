package dev.mcpcraft.core

import com.google.gson.JsonObject

class Tool(
    val name: String,
    val group: String,
    val effect: Effect,
    val description: String,
    val schema: JsonObject,
    /** Reaches other people: chat, commands, kicks, servers. */
    val openWorld: Boolean,
    /** The result can hold text written by players or the world. */
    val untrusted: Boolean,
    /** Called by the dashboard panel only; not listed to the model. */
    val appOnly: Boolean,
    val meta: JsonObject?,
    val run: (Args) -> Any?,
) {
    val title: String = name.replace('_', ' ').replaceFirstChar(Char::uppercase)
}
