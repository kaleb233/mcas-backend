package com.mcas.core.service

import com.mcas.core.api.badRequest
import com.mcas.core.Rules
import com.mcas.core.analysis.RestingVitals
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Tables
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import com.mcas.core.api.VitalDayDto
import com.mcas.core.api.VitalInput
import com.mcas.core.api.VitalsReportDto

/** Single measurements of pulse, blood pressure and SpO2, and their daily resting values. */
class VitalService(
    private val db: SqlDatabase,
    private val store: RowStore,
    private val entries: EntryService,
    private val zone: ZoneId,
) {
    fun create(input: VitalInput) = entries.create(Tables.vitalEntries, values(input), id = input.id, createdAt = input.createdAt) { it.toVitalDto() }

    fun update(id: String, input: VitalInput) = entries.update(Tables.vitalEntries, id, input.baseRev, values(input)) { it.toVitalDto() }

    /** Measurements and resting values of a range (default: the last 365 days). */
    fun report(fromRaw: String?, toRaw: String?): VitalsReportDto {
        val today = Instant.ofEpochMilli(store.now()).atZone(zone).toLocalDate()
        val to = toRaw?.let { Validation.date(it, "to") } ?: today.toString()
        val from = fromRaw?.let { Validation.date(it, "from") } ?: LocalDate.parse(to).minusDays(DEFAULT_DAYS).toString()
        if (to < from) badRequest("validation", "to must not be before from")
        if (ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(to)) > MAX_DAYS) badRequest("validation", "range too large")
        return db.read { conn ->
            val vitals = RestingVitals.load(conn, from, to)
            val inputs = DayService.reactionInputs(conn, from, to)
            val windows = RestingVitals.reactionWindows(inputs.events, inputs.episodes)
            val daily = RestingVitals.daily(vitals, windows)
            VitalsReportDto(
                from = from,
                to = to,
                primaryPosition = RestingVitals.primaryPosition(daily.values),
                entries = store.list(conn, Tables.vitalEntries, "deleted = 0 AND date BETWEEN ? AND ?", listOf(from, to), "timestamp DESC, rowid DESC")
                    .map { it.toVitalDto() },
                duringReactionIds = vitals.filter { RestingVitals.duringReaction(it.time, windows) }.map { it.id },
                days = daily.toSortedMap().map { (date, positions) -> VitalDayDto(date, positions) },
            )
        }
    }

    private fun values(input: VitalInput): Row {
        checkValues(input.heartRate, input.systolic, input.diastolic, input.spo2)
        if (input.heartRate == null && input.systolic == null && input.spo2 == null) {
            badRequest("validation", "at least one of pulse, blood pressure or SpO2 is required")
        }
        return mapOf(
            "date" to Validation.date(input.date),
            "timestamp" to Validation.timestamp(input.timestamp, "timestamp"),
            "position" to Validation.oneOf(input.position, "position", POSITIONS),
            "heartRate" to input.heartRate,
            "systolic" to input.systolic,
            "diastolic" to input.diastolic,
            "spo2" to input.spo2,
            "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
        )
    }

    companion object {
        val POSITIONS = RestingVitals.POSITIONS.toSet()
        private const val COMMENT_MAX = Rules.COMMENT_MAX
        private const val DEFAULT_DAYS = 365L
        private const val MAX_DAYS = 3700L

        /** Plausible ranges of a manual entry; blood pressure only as a pair. Shared with the stand test readings. */
        fun checkValues(heartRate: Int?, systolic: Int?, diastolic: Int?, spo2: Int?) {
            Validation.range(heartRate?.toLong(), "heartRate", Rules.HEART_RATE)
            Validation.range(systolic?.toLong(), "systolic", Rules.SYSTOLIC)
            Validation.range(diastolic?.toLong(), "diastolic", Rules.DIASTOLIC)
            Validation.range(spo2?.toLong(), "spo2", Rules.SPO2)
            if ((systolic == null) != (diastolic == null)) badRequest("validation", "systolic and diastolic belong together")
            if (systolic != null && diastolic != null && systolic <= diastolic) badRequest("validation", "systolic must be above diastolic")
        }
    }
}
