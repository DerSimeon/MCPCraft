package dev.mcpcraft.core

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** Checks values against the part of JSON Schema that [Params] writes, and fills in defaults. */
object Schema {
    fun validate(schema: JsonObject, value: JsonElement, path: String): JsonElement {
        fun bad(what: String): Nothing = fail("invalid_params", "${path.ifEmpty { "arguments" }}: $what")
        val primitive = if (value.isJsonPrimitive) value.asJsonPrimitive else null
        when (schema.string("type")) {
            "object" -> {
                if (!value.isJsonObject) bad("expected an object")
                return validateObject(schema, value.asJsonObject, path, ::bad)
            }
            "array" -> {
                if (!value.isJsonArray) bad("expected a list")
                val list = value.asJsonArray
                schema["minItems"]?.let { if (list.size() < it.asInt) bad("needs at least $it entries") }
                schema["maxItems"]?.let { if (list.size() > it.asInt) bad("takes at most $it entries") }
                val items = schema.child("items") ?: return list
                return JsonArray().apply { list.forEachIndexed { i, e -> add(validate(items, e, "$path[$i]")) } }
            }
            "string" -> {
                if (primitive?.isString != true) bad("expected a string")
                val s = primitive.asString
                schema["maxLength"]?.let { if (s.length > it.asInt) bad("longer than $it characters") }
                schema["pattern"]?.let { if (!Regex(it.asString).containsMatchIn(s)) bad("does not match ${it.asString}") }
                schema["enum"]?.asJsonArray?.let { e -> if (e.none { it.asString == s }) bad("must be one of ${e.joinToString { it.asString }}") }
            }
            "boolean" -> if (primitive?.isBoolean != true) bad("expected true or false")
            "integer", "number" -> {
                if (primitive?.isNumber != true) bad("expected a number")
                val n = primitive.asDouble
                if (!n.isFinite()) bad("expected a finite number")
                if (schema.string("type") == "integer" && n != Math.rint(n)) bad("expected a whole number")
                schema["minimum"]?.let { if (n < it.asDouble) bad("must be at least $it") }
                schema["maximum"]?.let { if (n > it.asDouble) bad("must be at most $it") }
            }
        }
        return value
    }

    private fun validateObject(schema: JsonObject, value: JsonObject, path: String, bad: (String) -> Nothing): JsonObject {
        val properties = schema.child("properties") ?: JsonObject()
        val extra = schema["additionalProperties"]
        val out = JsonObject()
        for ((key, v) in value.entrySet()) {
            val child = if (path.isEmpty()) key else "$path.$key"
            val known = properties.child(key)
            when {
                known != null -> if (!v.isJsonNull) out.add(key, validate(known, v, child))
                extra != null && extra.isJsonObject -> out.add(key, validate(extra.asJsonObject, v, child))
                extra != null && !extra.asBoolean -> bad("unknown parameter '$key' (known: ${properties.keySet().joinToString().ifEmpty { "none" }})")
                else -> out.add(key, v)
            }
        }
        for ((key, p) in properties.entrySet()) {
            if (!out.has(key)) p.asJsonObject["default"]?.let { out.add(key, it.deepCopy()) }
        }
        schema["required"]?.asJsonArray?.forEach { if (!out.has(it.asString)) bad("missing '${it.asString}'") }
        return out
    }
}
