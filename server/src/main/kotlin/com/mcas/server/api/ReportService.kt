package com.mcas.server.api

import com.mcas.core.service.DayService
import com.mcas.core.service.ReactionInputs
import com.mcas.core.service.ProfileService
import com.mcas.core.service.StandingIntakes
import com.mcas.core.service.TrialService
import com.mcas.core.service.Trials
import com.mcas.core.service.Validation
import com.mcas.core.service.toChallengeDto
import com.mcas.core.service.toEpisodeDto
import com.mcas.core.service.toScheduleDto
import com.mcas.core.service.toTrialDto
import com.mcas.core.api.badRequest
import com.mcas.core.store.string
import com.mcas.server.analysis.AnalysisData
import com.mcas.server.analysis.AnalysisService
import com.mcas.server.analysis.Category
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reactions
import com.mcas.core.analysis.RestingVitals
import com.mcas.core.analysis.Safety
import com.mcas.core.analysis.StandTestEvaluator
import com.mcas.server.analysis.Stats
import com.mcas.server.analysis.Window
import com.mcas.server.db.Database
import com.mcas.core.store.RowStore
import com.mcas.core.store.Seeds
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.Sql
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import com.mcas.core.api.DoctorReportDto
import com.mcas.core.api.ReportFoodsDto
import com.mcas.core.api.ReportIntakeDto
import com.mcas.core.api.ReportLabDto
import com.mcas.core.api.ReportMedicationUseDto
import com.mcas.core.api.ReportPhaseDto
import com.mcas.core.api.ReportReactionDto
import com.mcas.core.api.ReportRestingDto
import com.mcas.core.api.ReportStandTestDto
import com.mcas.core.api.ReportSummaryDto
import com.mcas.core.api.ReportSymptomDto
import com.mcas.core.api.ReportTriggersDto
import com.mcas.core.api.ReportWeekDto

/**
 * The doctor's report: what was logged in a period, put together with the existing rules and wording – no new
 * evaluation, no diagnosis (ADR 0008, ADR 0015). Read-only; the browser chooses sections and photos.
 */
class ReportService(
    private val db: Database,
    private val store: RowStore,
    private val zone: ZoneId,
    private val analysis: AnalysisService,
    private val labs: LabService,
    private val standTests: StandTestService,
    private val attachments: AttachmentService,
    private val profiles: ProfileService,
    private val trials: TrialService,
) {
    private class Intake(val medicationDefId: String, val date: String, val time: Long, val dose: Double?, val acute: Boolean, val assumed: Boolean = false)

    fun doctor(fromRaw: String?, toRaw: String?): DoctorReportDto {
        val now = store.now()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val to = toRaw?.let { LocalDate.parse(Validation.date(it, "to")) } ?: today
        val from = fromRaw?.let { LocalDate.parse(Validation.date(it, "from")) } ?: to.minusDays(DEFAULT_DAYS - 1)
        if (to.isBefore(from)) badRequest("validation", "to must not be before from")
        if (ChronoUnit.DAYS.between(from, to) > MAX_DAYS) badRequest("validation", "range too large")
        val fromS = from.toString()
        val toS = to.toString()

        // Services with their own reads first: no nested reads on the pool.
        val profile = profiles.get()
        val triggers = triggers()
        val labReport = labs.report()
        val labValues = labs.results(null, null, fromS, toS)
        val photos = attachments.list(null, null, null, fromS, toS, "PHOTO").filter { it.available && it.mime in PRINTABLE }
        val stands = standTests.list(fromS, toS).sortedBy { it.test.startTime }.map { item ->
            val result = StandTestEvaluator.assess(item.test)
            ReportStandTestDto(item.test, result.overall, result.baseline, result.heartRate, result.bloodPressure, result.doctorReasons)
        }

        // Only what the person has judged: the comparison alone is no finding.
        val judged = trials.list().filter { group -> group.trials.any { it.verdict != null } }
        return db.read { conn ->
            val data = AnalysisData.load(conn, zone, from, to, now)
            val inputs = DayService.reactionInputs(conn, fromS, toS)
            val intakes = intakes(conn, from, to)
            val reactions = reactions(conn, inputs, intakes, fromS, toS)
            val linkedTryptase = reactions.flatMap { it.tryptaseResultIds }.toSet()
            DoctorReportDto(
                from = fromS,
                to = toS,
                generatedAt = now,
                profile = profile,
                runningPhases = store.list(
                    // One that was switched off on the last day is not running any more.
                    conn, Tables.medicationSchedules, "deleted = 0 AND startDate <= ? AND (endDate IS NULL OR endDate > ? OR endDate = ? AND countsUntil = 0)",
                    listOf(toS, toS, toS), "startDate",
                ).map { it.toScheduleDto() },
                summary = summary(conn, data, inputs, fromS, toS),
                weeks = weeks(data, from, to),
                symptoms = symptoms(conn, fromS, toS),
                reactions = reactions,
                medications = medicationUse(conn, (intakes + planned(conn, from, to, now)).filter { it.date in fromS..toS }, data.days),
                phases = phases(data, minOf(today, to)),
                labs = labValues.groupBy { it.labTestId }.map { (testId, values) -> ReportLabDto(testId, values) },
                tryptase = labReport.tryptase.filter { it.date in fromS..toS || it.resultId in linkedTryptase }.sortedBy { it.date },
                triggers = triggers,
                challenges = store.list(conn, Tables.foodChallenges, "deleted = 0 AND status <> 'PLANNED'", orderBy = "startDate DESC")
                    .map { it.toChallengeDto() },
                trials = judged,
                medicationTrials = Trials.withMedication(conn, from, to).map { it.stored.toTrialDto() },
                foods = foods(conn),
                standTests = stands,
                photos = photos,
            )
        }
    }

    private fun summary(conn: Sql, data: AnalysisData, inputs: ReactionInputs, fromS: String, toS: String): ReportSummaryDto {
        val reactions = data.reactions(ReactionSource.entries.toSet(), 2)
        val perDay = reactionsPerDay(data)
        val vitals = RestingVitals.daily(RestingVitals.load(conn, fromS, toS), RestingVitals.reactionWindows(inputs.events, inputs.episodes))
        val position = RestingVitals.primaryPosition(vitals.values)
        val resting = position?.let { p ->
            val days = vitals.values.mapNotNull { day -> day.firstOrNull { it.position == p && it.count > 0 } }
            ReportRestingDto(
                position = p,
                days = days.size,
                heartRate = Stats.median(days.mapNotNull { it.heartRate })?.let { Stats.round(it, 1) },
                systolic = Stats.median(days.mapNotNull { it.systolic })?.let { Stats.round(it, 1) },
                diastolic = Stats.median(days.mapNotNull { it.diastolic })?.let { Stats.round(it, 1) },
            )
        }
        return ReportSummaryDto(
            days = data.days,
            observedDays = data.observed.count { it },
            reactionDays = (0 until data.days).count { perDay[it] > 0 || data.untimedSymptomDays[it] },
            reactions = reactions.size,
            approximateReactions = reactions.count { it.approximate },
            episodesByGrade = (1..4).map { grade -> data.episodes.count { it.grade == grade } },
            avgBurden = mean((0 until data.days).mapNotNull { data.burden[it]?.toDouble() }),
            avgEnergy = mean(data.logs.values.mapNotNull { it.energy?.toDouble() }),
            avgFluidMl = mean(data.fluid.filterNotNull().map { it.toDouble() })?.let { Stats.round(it, 0) },
            symptomFreeDays = data.logs.values.count { it.symptomFree == true },
            resting = resting,
            answeredEvenings = data.logs.values.count { it.complaints != null },
            worseDays = data.logs.values.count { it.complaints == 1 },
        )
    }

    private fun reactionsPerDay(data: AnalysisData): IntArray {
        val perDay = IntArray(data.days)
        data.reactions(ReactionSource.entries.toSet(), 2).forEach { r ->
            data.dayOf(r.start).takeIf { it in 0 until data.days }?.let { perDay[it]++ }
        }
        return perDay
    }

    private fun weeks(data: AnalysisData, from: LocalDate, to: LocalDate): List<ReportWeekDto> {
        val perDay = reactionsPerDay(data)
        return generateSequence(from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) { it.plusWeeks(1) }
            .takeWhile { !it.isAfter(to) }
            .map { monday ->
                val days = (0L..6L).map { ChronoUnit.DAYS.between(from, monday.plusDays(it)).toInt() }.filter { it in 0 until data.days }
                ReportWeekDto(
                    weekStart = monday.toString(),
                    reactions = days.sumOf { perDay[it] },
                    avgBurden = mean(days.mapNotNull { data.burden[it]?.toDouble() }),
                    avgEnergy = mean(days.mapNotNull { data.logs[it]?.energy?.toDouble() }),
                )
            }.toList()
    }

    /** Symptom entries of any severity plus SYMPTOM tags, by symptom; unlinked tags by their own name. */
    private fun symptoms(conn: Sql, fromS: String, toS: String): List<ReportSymptomDto> {
        class Acc(val organ: String, val defId: String?, val tagId: String?) {
            val days = HashSet<String>()
            var entries = 0
            var max = 0
        }
        val acc = LinkedHashMap<String, Acc>()
        fun add(key: String, organ: String, defId: String?, tagId: String?, date: String, severity: Int) {
            val a = acc.getOrPut(key) { Acc(organ, defId, tagId) }
            a.days += date
            a.entries++
            a.max = maxOf(a.max, severity)
        }
        conn.query(
            """
            SELECT e.date, e.symptomDefId, e.severity, d.organSystem FROM symptom_entries e JOIN symptom_defs d ON d.id = e.symptomDefId
            WHERE e.deleted = 0 AND e.date BETWEEN ? AND ?
            """.trimIndent(),
            fromS, toS,
        ) { rs -> add(rs.string(2), rs.string(4), rs.getString(2), null, rs.string(1), rs.getInt(3)) }
        conn.query(
            """
            SELECT t.date, g.id, g.symptomDefId, COALESCE(d.organSystem, 'OTHER') FROM day_tags t
            JOIN tags g ON g.id = t.tagId LEFT JOIN symptom_defs d ON d.id = g.symptomDefId
            WHERE t.deleted = 0 AND g.category = 'SYMPTOM' AND t.date BETWEEN ? AND ?
            """.trimIndent(),
            fromS, toS,
        ) { rs ->
            val defId = rs.getString(3)
            if (defId != null) add(defId, rs.string(4), defId, null, rs.string(1), 2)
            else add("tag:${rs.getString(2)}", "OTHER", null, rs.getString(2), rs.string(1), 2)
        }
        val order = Seeds.ORGAN_SYSTEMS
        return acc.values
            .map { ReportSymptomDto(it.organ, it.defId, it.tagId, it.days.size, it.entries, it.max) }
            .sortedWith(compareBy({ order.indexOf(it.organSystem).let { i -> if (i < 0) order.size else i } }, { -it.days }, { -it.entries }))
    }

    /** All intakes from a day before to a day after the period (reactions at the edges need their windows). */
    private fun intakes(conn: Sql, from: LocalDate, to: LocalDate): List<Intake> = conn.query(
        """
        SELECT e.medicationDefId, e.date, e.timestamp, e.dose, d.asNeeded, d.kind FROM medication_entries e
        JOIN medication_defs d ON d.id = e.medicationDefId
        WHERE e.deleted = 0 AND e.date BETWEEN ? AND ? ORDER BY e.timestamp
        """.trimIndent(),
        from.minusDays(1).toString(), to.plusDays(1).toString(),
    ) { rs ->
        Intake(
            medicationDefId = rs.string(1),
            date = rs.string(2),
            time = rs.getLong(3),
            dose = rs.getDouble(4).takeUnless { rs.wasNull() },
            acute = rs.getInt(5) != 0 || rs.getString(6) == "EMERGENCY",
        )
    }

    /** The planned intakes that count without an entry and were due by [now] (ADR 0023). */
    private fun planned(conn: Sql, from: LocalDate, to: LocalDate, now: Long): List<Intake> = StandingIntakes.between(conn, from, to, zone)
        .filter { it.taken && it.timestamp <= now }
        .map { Intake(it.medicationDefId, it.date, it.timestamp, it.dose, acute = false, assumed = true) }

    /** Episodes in the period and critical reactions without one, oldest first. */
    private fun reactions(conn: Sql, inputs: ReactionInputs, intakes: List<Intake>, fromS: String, toS: String): List<ReportReactionDto> {
        val episodes = store.list(conn, Tables.episodes, "deleted = 0 AND date BETWEEN ? AND ?", listOf(fromS, toS)).map { it.toEpisodeDto() }
            .associateBy { it.id }
        val symptomDefs = conn.query("SELECT id, symptomDefId FROM symptom_entries WHERE deleted = 0 AND date BETWEEN ? AND ?", fromS, toS) {
            it.getString(1) to it.getString(2)
        }.toMap()
        val tryptase = conn.query(
            "SELECT episodeId, id FROM lab_results WHERE deleted = 0 AND labTestId = ? AND context = 'ACUTE' AND episodeId IS NOT NULL ORDER BY date",
            Seeds.labTestId(Seeds.TRYPTASE),
        ) { it.string(1) to it.string(2) }.groupBy({ it.first }, { it.second })
        val photos = conn.query(
            "SELECT episodeId, COUNT(*) FROM attachments WHERE deleted = 0 AND kind = 'PHOTO' AND episodeId IS NOT NULL GROUP BY episodeId",
        ) { it.getString(1) to it.getInt(2) }.toMap()

        return Reactions.cluster(inputs.events, inputs.episodes)
            .filter { it.date in fromS..toS && (it.episodeId != null || Safety.critical(it)) }
            .map { reaction ->
                val episode = reaction.episodeId?.let(episodes::get)
                val eventEnd = reaction.events.maxOf { it.time + (it.durationMin ?: 0) * 60_000L }
                val end = if (episode != null) episode.endTime else eventEnd
                val windowEnd = (episode?.let { it.endTime ?: (it.startTime + Reactions.OPEN_EPISODE_MS) } ?: eventEnd) + ACUTE_AFTER_MS
                ReportReactionDto(
                    start = reaction.start,
                    date = reaction.date,
                    end = end,
                    episodeId = reaction.episodeId,
                    grade = reaction.grade,
                    maxSeverity = reaction.maxSeverity,
                    organSystems = reaction.organSystems.sorted(),
                    symptomDefIds = reaction.events.mapNotNull { symptomDefs[it.refId] }.distinct(),
                    critical = Safety.critical(reaction),
                    suspectedFoodIds = episode?.suspectedFoodIds.orEmpty(),
                    suspectedTagIds = episode?.suspectedTagIds.orEmpty(),
                    acuteMedications = intakes.filter { it.acute && it.time in (reaction.start - ACUTE_BEFORE_MS)..windowEnd }
                        .map { ReportIntakeDto(it.medicationDefId, it.time, it.dose) },
                    tryptaseResultIds = reaction.episodeId?.let { tryptase[it] }.orEmpty(),
                    photos = reaction.episodeId?.let { photos[it] } ?: 0,
                    comment = episode?.comment,
                )
            }
    }

    private fun medicationUse(conn: Sql, intakes: List<Intake>, days: Int): List<ReportMedicationUseDto> {
        val asNeeded = conn.query("SELECT id, asNeeded FROM medication_defs WHERE deleted = 0") { it.getString(1) to (it.getInt(2) != 0) }.toMap()
        return intakes.groupBy { it.medicationDefId }.map { (id, list) ->
            val rescue = asNeeded[id] == true
            ReportMedicationUseDto(
                medicationDefId = id,
                intakes = list.size,
                days = list.map { it.date }.distinct().size,
                asNeeded = rescue,
                per30Days = if (rescue && days > 0) Stats.round(list.count { !it.assumed } * 30.0 / days, 1) else null,
                assumed = list.count { it.assumed },
            )
        }.sortedWith(compareBy({ it.asNeeded }, { -it.intakes }))
    }

    /** Phases overlapping the period, with the adherence inside the period up to [last]. */
    private fun phases(data: AnalysisData, last: LocalDate): List<ReportPhaseDto> =
        data.schedules.filter { it.phase.start <= data.to && (it.phase.end ?: data.to) >= data.from }.map { schedule ->
            val result = data.intakes.adherence(schedule.medicationId, schedule.phase, data.from, last)
            ReportPhaseDto(
                schedule = schedule.dto,
                planned = result.planned,
                taken = result.taken,
                loggedDays = result.loggedDays,
                days = result.days.size,
                ratio = result.ratio?.let { Stats.round(it, 3) },
                assumed = result.assumed,
                skipped = result.skipped,
            )
        }

    private fun foods(conn: Sql): ReportFoodsDto {
        val byTolerance = conn.query(
            "SELECT id, tolerance FROM food_items WHERE deleted = 0 AND tolerance IN ('SAFE', 'DOSE_DEPENDENT', 'AVOID') ORDER BY name COLLATE NOCASE",
        ) { it.string(2) to it.string(1) }.groupBy({ it.first }, { it.second })
        return ReportFoodsDto(byTolerance["SAFE"].orEmpty(), byTolerance["DOSE_DEPENDENT"].orEmpty(), byTolerance["AVOID"].orEmpty())
    }

    /** "suspicious" and "watch" of the analysis page's default range; nothing without data or without a threshold. */
    private fun triggers(): ReportTriggersDto {
        val empty = ReportTriggersDto(
            available = false, from = null, to = null, window = Window.H0_8.key,
            sources = ReactionSource.entries.map { AnalysisService.sourceName(it) }.sorted(), minSeverity = 2,
            observedDays = 0, reactions = 0, tested = 0, chanceWatch = 0.0, suspicious = emptyList(), watch = emptyList(),
        )
        if (db.read { AnalysisService.dataBounds(it) } == null) return empty
        val report = analysis.triggers(analysis.params(null, null))
        if (report.threshold == null) return empty.copy(from = report.from, to = report.to, observedDays = report.observedDays, reactions = report.reactions)
        return ReportTriggersDto(
            available = true,
            from = report.from,
            to = report.to,
            window = report.window,
            sources = report.sources,
            minSeverity = report.minSeverity,
            observedDays = report.observedDays,
            reactions = report.reactions,
            tested = report.tested,
            chanceWatch = report.chanceWatch,
            suspicious = report.candidates.filter { it.category == Category.SUSPICIOUS.name },
            watch = report.candidates.filter { it.category == Category.WATCH.name },
        )
    }

    private fun mean(values: List<Double>): Double? = if (values.isEmpty()) null else Stats.round(values.average(), 2)

    companion object {
        /** Images the browser can show and the server makes thumbnails for (no EXIF in them). */
        val PRINTABLE = setOf("image/jpeg", "image/png")
        private const val DEFAULT_DAYS = 90L
        private const val MAX_DAYS = 3660L
        private const val ACUTE_BEFORE_MS = 30 * 60_000L
        private const val ACUTE_AFTER_MS = 2 * Reactions.HOUR
    }
}
