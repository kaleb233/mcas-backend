package com.mcas.server.importexport

/**
 * CSV dialect of the Android app's exporter: comma separated, fields quoted only when they
 * contain a comma, quote or line break, quotes doubled, records separated by \n.
 * Empty unquoted fields are read as null (the app writes null as an empty field).
 */
object Csv {
    fun parse(text: String): List<List<String?>> {
        val records = ArrayList<List<String?>>()
        var record = ArrayList<String?>()
        val field = StringBuilder()
        var inQuotes = false
        var wasQuoted = false
        var i = 0
        val input = text.removePrefix("﻿")

        fun endField() {
            record += if (field.isEmpty() && !wasQuoted) null else field.toString()
            field.setLength(0)
            wasQuoted = false
        }

        fun endRecord() {
            endField()
            if (!(record.size == 1 && record[0] == null)) records += record
            record = ArrayList()
        }

        while (i < input.length) {
            val c = input[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> {
                        inQuotes = true
                        wasQuoted = true
                    }
                    ',' -> endField()
                    '\n' -> endRecord()
                    '\r' -> if (i + 1 < input.length && input[i + 1] == '\n') Unit else endRecord()
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || wasQuoted || record.isNotEmpty()) endRecord()
        return records
    }

    fun formatRecord(values: List<String?>): String = values.joinToString(",") { escape(it) }

    private fun escape(value: String?): String {
        if (value == null) return ""
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }

    /** Formats a column value like the app does: booleans as true/false, numbers via toString. */
    fun formatValue(value: Any?): String? = when (value) {
        null -> null
        is List<*> -> com.mcas.core.store.Values.toDb(value) as String
        is Double -> if (value == Math.floor(value) && !value.isInfinite() && kotlin.math.abs(value) < 1e15) {
            value.toLong().toString() + ".0"
        } else {
            value.toString()
        }
        else -> value.toString()
    }
}
