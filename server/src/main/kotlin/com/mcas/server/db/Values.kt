package com.mcas.server.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

typealias Row = Map<String, Any?>

class ValueException(message: String) : IllegalArgumentException(message)

object Values {
    /** Converts any loosely typed value (JDBC, CSV text, JSON) to the column's canonical Kotlin type. */
    fun coerce(col: Col, value: Any?): Any? {
        if (value == null || (value is String && value.isEmpty() && col.type != ColType.TEXT)) {
            return if (col.nullable) null else col.default ?: throw ValueException("${col.name} is required")
        }
        return when (col.type) {
            ColType.JSON_LIST -> when (value) {
                is List<*> -> value.filterNotNull().map { it.toString() }.distinct().sorted()
                is String -> runCatching {
                    Json.parseToJsonElement(value).jsonArray.map { it.jsonPrimitive.content }.distinct().sorted()
                }.getOrElse { throw ValueException("${col.name}: not a JSON list") }
                else -> throw ValueException("${col.name}: unsupported value")
            }
            ColType.JSON -> when (value) {
                is JsonElement -> value
                is String -> runCatching { Json.parseToJsonElement(value) }.getOrElse { throw ValueException("${col.name}: not JSON") }
                is List<*>, is Map<*, *> -> toJson(value)
                else -> throw ValueException("${col.name}: unsupported value")
            }
            ColType.TEXT -> value.toString()
            ColType.INT -> when (value) {
                is Number -> value.toLong()
                is Boolean -> if (value) 1L else 0L
                is String -> value.trim().toLongOrNull()
                    ?: value.trim().toDoubleOrNull()?.toLong()
                    ?: throw ValueException("${col.name}: not an integer: $value")
                else -> throw ValueException("${col.name}: unsupported value")
            }
            ColType.REAL -> when (value) {
                is Number -> value.toDouble()
                is String -> value.trim().replace(',', '.').toDoubleOrNull()
                    ?: throw ValueException("${col.name}: not a number: $value")
                else -> throw ValueException("${col.name}: unsupported value")
            }
            ColType.BOOL -> when (value) {
                is Boolean -> value
                is Number -> value.toLong() != 0L
                is String -> when (value.trim().lowercase()) {
                    "true", "1" -> true
                    "false", "0" -> false
                    else -> throw ValueException("${col.name}: not a boolean: $value")
                }
                else -> throw ValueException("${col.name}: unsupported value")
            }
        }
    }

    /** Fills every column: explicit values first, then [existing], then column defaults. */
    fun complete(spec: TableSpec, values: Row, existing: Row?, now: Long): Row {
        val out = LinkedHashMap<String, Any?>()
        for (col in spec.cols) {
            out[col.name] = when {
                values.containsKey(col.name) -> coerce(col, values[col.name])
                existing != null && existing.containsKey(col.name) -> existing[col.name]
                col.name == "createdAt" || col.name == "updatedAt" -> now
                else -> coerce(col, null)
            }
        }
        return out
    }

    fun same(a: Any?, b: Any?): Boolean = when {
        a == null || b == null -> a == b
        a is JsonElement || b is JsonElement -> toJson(a) == toJson(b)
        a is Number && b is Number -> {
            val ad = a.toDouble()
            val bd = b.toDouble()
            ad == bd
        }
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

    fun rowToJson(row: Row): JsonObject = JsonObject(row.mapValues { toJson(it.value) })

    /** Value as written to a column: lists and JSON documents become JSON text. */
    fun toDb(value: Any?): Any? = when (value) {
        is JsonElement -> value.toString()
        is List<*> -> toJson(value).toString()
        else -> value
    }

    /** Decodes a snapshot written by [rowToJson]; numbers come back as Long or Double. */
    fun jsonToRow(json: JsonObject): Row = json.mapValues { (_, element) -> fromJson(element) }

    fun fromJson(element: JsonElement): Any? = when (element) {
        is JsonNull -> null
        is JsonPrimitive -> when {
            element.isString -> element.content
            element.booleanOrNull != null -> element.booleanOrNull
            element.longOrNull != null -> element.longOrNull
            else -> element.doubleOrNull
        }
        is JsonArray -> element.map { fromJson(it) }
        is JsonObject -> jsonToRow(element)
    }
}
