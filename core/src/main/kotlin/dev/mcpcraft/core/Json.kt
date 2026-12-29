package dev.mcpcraft.core

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

val gson: Gson = GsonBuilder().disableHtmlEscaping().create()
val prettyGson: Gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()

/** Builds a JSON object; null values are left out. */
fun obj(vararg entries: Pair<String, Any?>): JsonObject = JsonObject().apply {
    for ((k, v) in entries) if (v != null) add(k, json(v))
}

fun json(value: Any?): JsonElement = when (value) {
    null -> JsonNull.INSTANCE
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    // NaN and infinity are not JSON.
    is Double -> if (value.isFinite()) JsonPrimitive(Math.round(value * 1000) / 1000.0) else JsonNull.INSTANCE
    is Float -> json(value.toDouble())
    is Number -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject().apply { value.forEach { (k, v) -> if (v != null) add(k.toString(), json(v)) } }
    is Iterable<*> -> JsonArray().apply { value.forEach { add(json(it)) } }
    is Enum<*> -> JsonPrimitive(value.name.lowercase())
    else -> gson.toJsonTree(value)
}

operator fun JsonObject.set(key: String, value: Any?) {
    if (value == null) remove(key) else add(key, json(value))
}

fun JsonObject.string(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString
fun JsonObject.child(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
