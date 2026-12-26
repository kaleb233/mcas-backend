package com.mcas.server.api

import com.mcas.core.Rules
import com.mcas.core.analysis.Reactions
import com.mcas.core.analysis.RestingVitals
import com.mcas.core.analysis.Safety
import com.mcas.core.analysis.StandTestEvaluator
import com.mcas.core.api.ConditionMedicationDto
import com.mcas.core.api.ConditionScheduleDto
import com.mcas.core.api.StandTestConditionsDto
import com.mcas.core.api.StandTestDto
import com.mcas.core.api.StandTestEvaluationDto
import com.mcas.core.api.StandTestInput
import com.mcas.core.api.StandTestItemDto
import com.mcas.core.api.StandTestPrecheckDto
import com.mcas.core.api.StandTestReadingDto
import com.mcas.core.api.badRequest
import com.mcas.core.api.notFound
import com.mcas.core.service.DayService
import com.mcas.core.service.EntryService
import com.mcas.core.service.StandingIntakes
import com.mcas.core.service.Trial
import com.mcas.core.service.Trials
import com.mcas.core.service.Validation
import com.mcas.core.service.VitalService
import com.mcas.core.service.toStandTestDto
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.string
import com.mcas.server.AppJson
import com.mcas.server.db.Database
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.builtins.ListSerializer

/**
 * Stand tests. The browser runs the guided test and sends the finished document; the server validates it
 * and evaluates it on every read. The safety checklist is a confirmation in the browser, not a lock here.
 */
class StandTestService(
    private val db: Database,
    private val store: RowStore,
    private val entries: EntryService,
    private val zone: ZoneId,
) {
    fun list(from: String?, to: String?): List<StandTestItemDto> = db.read { conn ->
        val where = StringBuilder("deleted = 0")
        val args = mutableListOf<Any?>()
        from?.let { where.append(" AND date >= ?"); args += Validation.date(it, "from") }
        to?.let { where.append(" AND date <= ?"); args += Validation.date(it, "to") }
        store.list(conn, Tables.standTests, where.toString(), args, "startTime DESC, rowid DESC")
            .map { StandTestEvaluator.item(it.toStandTestDto()) }
    }

    fun create(input: StandTestInput) =
        entries.create(Tables.standTests, values(input), id = input.id, createdAt = input.createdAt) { it.toStandTestDto() }

    fun update(id: String, input: StandTestInput) =
        entries.update(Tables.standTests, id, input.baseRev, values(input)) { it.toStandTestDto() }

    fun evaluation(id: String): StandTestEvaluationDto = db.read { conn ->
        val test = store.get(conn, Tables.standTests, id)?.takeUnless { it.deleted }?.toStandTestDto() ?: notFound("stand_tests/$id")
        StandTestEvaluator.evaluate(test, conditions(conn, test))
    }

    /** Before a guided test: reactions in the last 24 h, severe ones in the last 72 h. */
    fun precheck(): StandTestPrecheckDto = db.read { conn ->
        val now = store.now()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val inputs = DayService.reactionInputs(conn, today.minusDays(4).toString(), today.toString())
        val recent = RestingVitals.reactionWindows(inputs.events, inputs.episodes)
            .filter { it.start <= now && it.end >= now - DAY_MS }
        val severe = Reactions.cluster(inputs.events, inputs.episodes)
            .any { it.start in (now - Safety.SEVERE_WINDOW_MS)..now && Safety.critical(it) }
        StandTestPrecheckDto(recent.isNotEmpty(), recent.maxOfOrNull { it.start }, severe)
    }

    /** What else was going on around the test, read from the journal. */
    internal fun conditions(conn: Sql, test: StandTestDto): StandTestConditionsDto {
        val start = test.startTime
        val end = StandTestEvaluator.endTime(test)
        val entries = conn.query(
            "SELECT medicationDefId, timestamp, dose FROM medication_entries WHERE deleted = 0 AND timestamp BETWEEN ? AND ? ORDER BY timestamp",
            start - DAY_MS, start,
        ) { rs -> ConditionMedicationDto(rs.string(1), rs.getLong(2), rs.getDouble(3).takeUnless { rs.wasNull() }) }
        val planned = StandingIntakes.between(conn, LocalDate.parse(test.date).minusDays(1), LocalDate.parse(test.date), zone)
            .filter { it.taken && it.timestamp in (start - DAY_MS)..start }
            .map { ConditionMedicationDto(it.medicationDefId, it.timestamp, it.dose, assumed = true) }
        val phases = conn.query(
            """
            SELECT medicationDefId, startDate, dose, timesPerDay, everyDays FROM medication_schedules
            WHERE deleted = 0 AND startDate <= ?1 AND (endDate IS NULL OR endDate >= ?1) AND (countsUntil = 0 OR countsUntil > ?2) ORDER BY startDate
            """.trimIndent(),
            test.date, start,
        ) { rs ->
            ConditionScheduleDto(rs.string(1), rs.string(2), rs.getDouble(3).takeUnless { rs.wasNull() }, rs.getInt(4).takeUnless { rs.wasNull() }, rs.getInt(5))
        }
        val meals = conn.query(
            "SELECT timestamp FROM meal_entries WHERE deleted = 0 AND timestamp BETWEEN ? AND ? ORDER BY timestamp",
            start - BEFORE_MS, start,
        ) { it.getLong(1) }
        val fluid = conn.query(
            "SELECT COALESCE(SUM(volumeMl), 0) FROM drink_entries WHERE deleted = 0 AND timestamp BETWEEN ? AND ?",
            start - BEFORE_MS, start,
        ) { it.getInt(1) }.first()
        val day = LocalDate.parse(test.date)
        val tried = Trials.withMedication(conn, day, day).filter { day !in it.skipped && start in it.begins(zone) until it.ends(zone) }
        val inputs = DayService.reactionInputs(conn, day.minusDays(2).toString(), day.plusDays(1).toString())
        val windows = RestingVitals.reactionWindows(inputs.events, inputs.episodes)
        return StandTestConditionsDto(
            medications = (entries + planned).sortedBy { it.timestamp },
            schedules = regular(phases, tried),
            mealsBefore = meals.size,
            lastMealTime = meals.lastOrNull(),
            fluidBeforeMl = fluid,
            reactionBefore = windows.any { it.start < start && it.end >= start - DAY_MS },
            reactionDuring = windows.any { it.start <= end && it.end >= start },
        )
    }

    /** What is taken regularly as the [phases] and the trials beside them say (ADR 0025): left out it is not taken, whatever is planned. */
    private fun regular(phases: List<ConditionScheduleDto>, tried: List<Trial>): List<ConditionScheduleDto> = phases.mapNotNull { phase ->
        val trial = tried.lastOrNull { it.medicationDefId == phase.medicationDefId } ?: return@mapNotNull phase
        if (trial.kind == Rules.Trials.OMIT) null else phase.copy(dose = trial.dose, timesPerDay = trial.times.size.takeIf { it > 0 } ?: phase.timesPerDay)
    } + tried.filter { it.kind == Rules.Trials.MEDICATION }.map { ConditionScheduleDto(it.medicationDefId!!, it.start.toString(), it.dose, it.times.size, it.everyDays) }

    private fun values(input: StandTestInput): Row {
        val status = Validation.oneOf(input.status, "status", StandTestEvaluator.STATUSES)
        val aborted = status == "ABORTED"
        val abortReason = Validation.oneOf(input.abortReason, "abortReason", StandTestEvaluator.ABORT_REASONS, nullable = true)
        if (aborted && abortReason == null) badRequest("validation", "abortReason is required for an aborted test")
        val abortedAt = Validation.range(input.abortedAtMinute?.toLong(), "abortedAtMinute", 0, MAX_MINUTE.toLong())
        if (input.readings.isEmpty() || input.readings.size > MAX_READINGS) badRequest("validation", "1-$MAX_READINGS readings are required")
        val readings = input.readings.map(::reading)
        val duplicate = readings.groupingBy { it.phase to it.minute }.eachCount().entries.firstOrNull { it.value > 1 }?.key
        if (duplicate != null) badRequest("validation", "two readings for ${duplicate.first} minute ${duplicate.second}")
        val sorted = readings.sortedWith(compareBy({ if (it.phase == StandTestEvaluator.SUPINE) 0 else 1 }, { it.minute }))
        return mapOf(
            "date" to Validation.date(input.date),
            "startTime" to Validation.timestamp(input.startTime, "startTime"),
            "protocol" to Validation.oneOf(input.protocol, "protocol", StandTestEvaluator.PROTOCOLS),
            "mode" to Validation.oneOf(input.mode, "mode", StandTestEvaluator.MODES),
            "status" to status,
            "abortedAtMinute" to if (aborted) abortedAt?.toInt() else null,
            "abortReason" to if (aborted) abortReason else null,
            "readings" to AppJson.encodeToJsonElement(ListSerializer(StandTestReadingDto.serializer()), sorted),
            "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
        )
    }

    private fun reading(input: StandTestReadingDto): StandTestReadingDto {
        val phase = Validation.oneOf(input.phase, "phase", StandTestEvaluator.PHASES)!!
        val first = if (phase == StandTestEvaluator.SUPINE) 1 else 0
        Validation.range(input.minute.toLong(), "minute", first.toLong(), MAX_MINUTE.toLong())
        VitalService.checkValues(input.heartRate, input.systolic, input.diastolic, input.spo2)
        input.symptoms.firstOrNull { it !in StandTestEvaluator.SYMPTOMS }?.let { badRequest("validation", "unknown symptom $it") }
        val symptoms = StandTestEvaluator.SYMPTOMS.filter { it in input.symptoms }
        if (input.heartRate == null && input.systolic == null && input.spo2 == null && symptoms.isEmpty()) {
            badRequest("validation", "a reading needs a value or a symptom")
        }
        return input.copy(phase = phase, symptoms = symptoms)
    }

    companion object {
        private const val MAX_MINUTE = 30
        private const val MAX_READINGS = 2 * MAX_MINUTE + 1
        private const val COMMENT_MAX = 2000
        private const val DAY_MS = 24 * Reactions.HOUR
        private const val BEFORE_MS = 2 * Reactions.HOUR
    }
}
