package com.mcas.server.api

import java.time.LocalDate
import java.time.format.DateTimeParseException

object Validation {
    val FOOD_CATEGORIES = setOf("MEAT", "FISH", "DAIRY", "GRAIN", "VEGETABLE", "FRUIT", "SWEET", "OTHER")
    val MEAL_SIZES = setOf("SMALL", "LARGE", "SNACK")
    val MEAL_PREPARATIONS = setOf("FRESH", "LEFTOVER", "PROCESSED", "EATING_OUT")
    val TAG_CATEGORIES = setOf("TRIGGER", "ACTIVITY", "SYMPTOM", "ENVIRONMENT", "OTHER")
    val TOLERANCES = setOf("UNKNOWN", "SAFE", "DOSE_DEPENDENT", "AVOID", "TESTING")
    val MEDICATION_KINDS = setOf("H1", "H2", "STABILIZER", "LEUKOTRIENE", "EMERGENCY", "SUPPLEMENT", "OTHER")
    val ORGAN_SYSTEMS = com.mcas.server.db.Seeds.ORGAN_SYSTEMS.toSet()

    fun date(value: String?, field: String = "date"): String {
        if (value == null) badRequest("validation", "$field is required")
        return try {
            LocalDate.parse(value).toString()
        } catch (_: DateTimeParseException) {
            badRequest("validation", "$field must be YYYY-MM-DD")
        }
    }

    fun text(value: String?, field: String, max: Int, required: Boolean = false): String? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() }
        if (required && trimmed == null) badRequest("validation", "$field is required")
        if (trimmed != null && trimmed.length > max) badRequest("validation", "$field is too long (max $max)")
        return trimmed
    }

    fun oneOf(value: String?, field: String, allowed: Set<String>, nullable: Boolean = false): String? {
        if (value == null) {
            if (nullable) return null
            badRequest("validation", "$field is required")
        }
        if (value !in allowed) badRequest("validation", "$field must be one of ${allowed.joinToString()}")
        return value
    }

    fun range(value: Long?, field: String, min: Long, max: Long): Long? {
        if (value != null && (value < min || value > max)) badRequest("validation", "$field must be between $min and $max")
        return value
    }

    fun range(value: Double?, field: String, min: Double, max: Double): Double? {
        if (value != null && (value.isNaN() || value < min || value > max)) {
            badRequest("validation", "$field must be between $min and $max")
        }
        return value
    }

    fun timestamp(value: Long?, field: String): Long {
        if (value == null) badRequest("validation", "$field is required")
        return range(value, field, 946684800000L, 4102444800000L)!!
    }
}
