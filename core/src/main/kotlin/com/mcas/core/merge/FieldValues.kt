package com.mcas.core.merge

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A row as a map of field name to value (String, Long/Double, Boolean, List of ids, JSON document or null). */
typealias Row = Map<String, Any?>

object FieldValues {
    /** Equality as stored: numbers by value, id lists ignoring order, JSON documents structurally. */
    fun same(a: Any?, b: Any?): Boolean = when {
        a == null || b == null -> a == b
        a is JsonElement || b is JsonElement -> toJson(a) == toJson(b)
        a is Number && b is Number -> a.toDouble() == b.toDouble()
        a is List<*> && b is List<*> -> a.map { it.toString() }.sorted() == b.map { it.toString() }.sorted()
        else -> a == b
    }

    fun toJson(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is List<*> -> JsonArray(value.map { toJson(it) })
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to toJson(v) })
        else -> JsonPrimitive(value.toString())
    }
}
