package dev.mcpcraft.core

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Declares a tool's parameters as JSON Schema. A parameter with a default is optional. */
class Params {
    private val properties = JsonObject()
    private val required = JsonArray()

    fun schema(): JsonObject = obj("type" to "object", "properties" to properties).apply {
        if (required.size() > 0) add("required", required)
        addProperty("additionalProperties", false)
    }

    fun param(name: String, schema: JsonObject, description: String? = null, optional: Boolean = false, default: Any? = null) {
        if (description != null) schema["description"] = description
        if (default != null) schema["default"] = default
        properties.add(name, schema)
        if (!optional && default == null) required.add(name)
    }

    fun string(
        name: String, description: String? = null, optional: Boolean = false, default: String? = null,
        max: Int? = null, pattern: String? = null,
    ) = param(name, obj("type" to "string", "maxLength" to max, "pattern" to pattern), description, optional, default)

    fun choice(name: String, vararg values: String, description: String? = null, optional: Boolean = false, default: String? = null) =
        param(name, obj("type" to "string", "enum" to values.toList()), description, optional, default)

    fun int(name: String, range: IntRange? = null, description: String? = null, optional: Boolean = false, default: Int? = null) =
        param(name, obj("type" to "integer", "minimum" to range?.first, "maximum" to range?.last), description, optional, default)

    fun number(name: String, range: ClosedRange<Double>? = null, description: String? = null, optional: Boolean = false, default: Double? = null) =
        param(name, obj("type" to "number", "minimum" to range?.start, "maximum" to range?.endInclusive), description, optional, default)

    fun bool(name: String, description: String? = null, optional: Boolean = true, default: Boolean? = null) =
        param(name, obj("type" to "boolean"), description, optional, default)

    fun list(name: String, items: JsonObject, description: String? = null, optional: Boolean = false, size: IntRange? = null) =
        param(name, obj("type" to "array", "items" to items, "minItems" to size?.first, "maxItems" to size?.last), description, optional)

    fun strings(name: String, description: String? = null, optional: Boolean = false, size: IntRange? = null) =
        list(name, obj("type" to "string"), description, optional, size)

    fun nested(name: String, description: String? = null, optional: Boolean = false, body: Params.() -> Unit) =
        param(name, Params().apply(body).schema(), description, optional)

    /** x, y and z of this object itself. */
    fun position(optional: Boolean = false) {
        number("x", description = "X coordinate (east/west).", optional = optional)
        number("y", description = "Y coordinate (height).", optional = optional)
        number("z", description = "Z coordinate (north/south).", optional = optional)
    }

    fun vec(name: String, description: String? = null, optional: Boolean = false) = nested(name, description, optional) { position() }

    fun dimension() = string("dimension", "Dimension id, e.g. \"minecraft:the_nether\". Defaults to the player's dimension, else the overworld.", optional = true)
}
