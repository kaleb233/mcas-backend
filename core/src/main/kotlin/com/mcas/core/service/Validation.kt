package com.mcas.core.service

import com.mcas.core.api.badRequest
import com.mcas.core.Rules
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException

object Validation {
    val FOOD_CATEGORIES = Rules.FOOD_CATEGORIES
    val MEAL_SIZES = Rules.MEAL_SIZES
    val MEAL_PREPARATIONS = Rules.MEAL_PREPARATIONS
    val TAG_CATEGORIES = Rules.TAG_CATEGORIES
    val TOLERANCES = Rules.TOLERANCES
    val MEDICATION_KINDS = Rules.MEDICATION_KINDS
    val ORGAN_SYSTEMS = Rules.ORGAN_SYSTEMS.toSet()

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

    fun range(value: Long?, field: String, limits: LongRange): Long? = range(value, field, limits.first, limits.last)

    fun range(value: Double?, field: String, limits: ClosedFloatingPointRange<Double>): Double? =
        range(value, field, limits.start, limits.endInclusive)

    /** `HH:mm` and nothing else. */
    fun clockTime(value: String, field: String): LocalTime = try {
        if (value.length != 5) badRequest("validation", "$field must be HH:mm")
        LocalTime.parse(value)
    } catch (_: DateTimeParseException) {
        badRequest("validation", "$field must be HH:mm")
    }

    /** The clock times of a day, sorted, each once. */
    fun clockTimes(values: List<String>, field: String = "times"): List<LocalTime> {
        if (values.size > Rules.INTAKES_PER_DAY.last) badRequest("validation", "too many $field")
        return values.map { clockTime(it, field) }.distinct().sorted()
    }

    fun timestamp(value: Long?, field: String): Long {
        if (value == null) badRequest("validation", "$field is required")
        return range(value, field, Rules.TIMESTAMP.first, Rules.TIMESTAMP.last)!!
    }
}
