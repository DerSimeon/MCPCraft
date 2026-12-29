package dev.mcpcraft.core

import com.google.gson.JsonObject

/** Validated arguments. Accessors without "OrNull" are for required or defaulted parameters. */
class Args(val json: JsonObject) {
    fun has(key: String) = json.has(key)
    fun str(key: String): String = json[key].asString
    fun strOrNull(key: String): String? = json[key]?.asString
    fun int(key: String): Int = json[key].asDouble.toInt()
    fun intOrNull(key: String): Int? = json[key]?.asDouble?.toInt()
    fun num(key: String): Double = json[key].asDouble
    fun numOrNull(key: String): Double? = json[key]?.asDouble
    fun bool(key: String): Boolean = json[key]?.asBoolean ?: false
    fun boolOrNull(key: String): Boolean? = json[key]?.asBoolean
    fun child(key: String): Args = Args(json[key].asJsonObject)
    fun childOrNull(key: String): Args? = json.child(key)?.let(::Args)
    fun strings(key: String): List<String> = json[key]?.asJsonArray?.map { it.asString } ?: emptyList()
    fun children(key: String): List<Args> = json[key]?.asJsonArray?.map { Args(it.asJsonObject) } ?: emptyList()
}
