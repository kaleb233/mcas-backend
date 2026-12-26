package com.mcas.core.service

import com.mcas.core.analysis.DayOutcome
import com.mcas.core.api.Crud
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.badRequest
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The path and query parameters of a call. */
interface Params {
    /** The path parameter [name]; fails with 400 if it is missing. */
    fun path(name: String): String

    fun query(name: String): String?
}

/**
 * The endpoints that server and phone answer with the same code (ADR 0021): journal, days and episodes, catalogues,
 * profile, vitals, the regular medication (ADR 0023), the evening answer (ADR 0024), trials (ADR 0025) and what stands out
 * (ADR 0026), each mapped to its service call with default ranges and parameter checks. The server registers a route for each of [endpoints]; the phone's local API calls [handle]. Writes run in
 * the caller's [WriteContext].
 */
class Operations(
    private val entries: EntryService,
    private val days: DayService,
    private val profile: ProfileService,
    private val vitals: VitalService,
    private val schedules: ScheduleService,
    private val evenings: EveningService,
    private val trials: TrialService,
    private val findings: FindingsService,
    private val clock: () -> Long,
    private val zone: ZoneId,
) {
    private val handlers = LinkedHashMap<Endpoint<*, *>, (Any?, Params) -> Any?>()

    /** Every endpoint answered here, in registration order. */
    val endpoints: Set<Endpoint<*, *>> get() = handlers.keys

    /** Answers [endpoint] with [input] (Unit for none); throws [com.mcas.core.api.ApiException] like the server. */
    @Suppress("UNCHECKED_CAST")
    fun <I, O> handle(endpoint: Endpoint<I, O>, input: I, params: Params): O {
        val handler = handlers[endpoint] ?: throw IllegalArgumentException("not answered here: ${endpoint.method} ${endpoint.path}")
        return handler(input, params) as O
    }

    private fun <I, O> on(endpoint: Endpoint<I, O>, handler: (I, Params) -> O) {
        @Suppress("UNCHECKED_CAST")
        handlers[endpoint] = handler as (Any?, Params) -> Any?
    }

    private fun <I, D> crud(
        endpoints: Crud<I, D>, spec: TableSpec, create: (I) -> D, update: (String, I) -> D,
        delete: (String, Long?) -> Unit = { id, baseRev -> entries.delete(spec, id, baseRev) },
    ) {
        on(endpoints.create) { input, _ -> create(input) }
        on(endpoints.update) { input, p -> update(p.path("id"), input) }
        on(endpoints.delete) { _, p -> delete(p.path("id"), p.query("baseRev")?.toLongOrNull()) }
    }

    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()

    /** `to` defaults to today and `from` to [days] before `to`. */
    private fun range(p: Params, days: Long): Pair<String, String> {
        val to = p.query("to")?.let { Validation.date(it, "to") } ?: today().toString()
        val from = p.query("from")?.let { Validation.date(it, "from") } ?: LocalDate.parse(to).minusDays(days).toString()
        return from to to
    }

    init {
        on(Endpoints.days) { _, p ->
            val (from, to) = range(p, 30)
            days.summaries(from, to)
        }
        on(Endpoints.day) { _, p -> days.detail(Validation.date(p.path("date"))) }
        on(Endpoints.patchDailyLog) { input, p -> entries.patchDailyLog(p.path("date"), input, p.query("baseRev")?.toLongOrNull()) }
        on(Endpoints.evening) { input, p -> evenings.answer(p.path("date"), input) }
        on(Endpoints.enterUsualMeal) { input, p -> evenings.enterUsualMeal(p.path("id"), input) }

        crud(Endpoints.drinks, Tables.drinkEntries, entries::createDrink, entries::updateDrink)
        crud(Endpoints.meals, Tables.mealEntries, entries::createMeal, entries::updateMeal)
        crud(Endpoints.medicationEntries, Tables.medicationEntries, entries::createMedicationEntry, entries::updateMedicationEntry)
        crud(Endpoints.dayTags, Tables.dayTags, entries::createDayTag, entries::updateDayTag)
        crud(Endpoints.nightEntries, Tables.nightEntries, entries::createNightEntry, entries::updateNightEntry)
        crud(Endpoints.symptomEntries, Tables.symptomEntries, entries::createSymptomEntry, entries::updateSymptomEntry)
        crud(Endpoints.episodes, Tables.episodes, entries::createEpisode, entries::updateEpisode)

        on(Endpoints.episodeList) { _, p ->
            val (from, to) = range(p, 365)
            days.episodes(from, to)
        }
        on(Endpoints.timeline) { _, p ->
            val from = p.query("from")?.toLongOrNull() ?: badRequest(ErrorCodes.VALIDATION, "from (epoch ms) is required")
            val to = p.query("to")?.toLongOrNull() ?: badRequest(ErrorCodes.VALIDATION, "to (epoch ms) is required")
            days.timeline(from, to)
        }

        on(Endpoints.catalog) { _, _ -> entries.catalog() }
        crud(Endpoints.containers, Tables.containers, entries::createContainer, entries::updateContainer)
        crud(Endpoints.foods, Tables.foodItems, entries::createFood, entries::updateFood)
        crud(Endpoints.tags, Tables.tags, entries::createTag, entries::updateTag)
        crud(Endpoints.medications, Tables.medicationDefs, entries::createMedicationDef, entries::updateMedicationDef)
        crud(Endpoints.symptoms, Tables.symptomDefs, entries::createSymptomDef, entries::updateSymptomDef)
        crud(Endpoints.usualMeals, Tables.usualMeals, evenings::createUsualMeal, evenings::updateUsualMeal)

        on(Endpoints.scheduleList) { _, _ -> schedules.list() }
        crud(Endpoints.schedules, Tables.medicationSchedules, schedules::create, schedules::update, schedules::delete)
        on(Endpoints.changeSchedule) { input, p -> schedules.change(p.path("id"), input) }
        on(Endpoints.stopMedication) { input, p -> schedules.stop(p.path("id"), input) }
        on(Endpoints.resumeMedication) { input, p -> schedules.resume(p.path("id"), input) }
        on(Endpoints.saveIntakeException) { input, _ -> schedules.note(input) }

        on(Endpoints.trialList) { _, _ -> trials.list() }
        on(Endpoints.trialCheck) { _, p ->
            trials.check(
                p.query("kind"), p.query("foodItemId"), p.query("medicationDefId"), p.query("title"), p.query("dose")?.toDoubleOrNull(),
                p.query("startDate") ?: badRequest(ErrorCodes.VALIDATION, "startDate is required"), p.query("endDate") ?: badRequest(ErrorCodes.VALIDATION, "endDate is required"),
            )
        }
        on(Endpoints.trialReport) { _, p -> trials.report(p.path("id")) }
        crud(Endpoints.trials, Tables.trials, trials::create, trials::update, trials::delete)
        on(Endpoints.endTrial) { input, p -> trials.end(p.path("id"), input) }
        on(Endpoints.setTrialDay) { input, p -> trials.setDay(p.path("id"), p.path("date"), input) }
        on(Endpoints.setTrialVerdict) { input, p -> trials.setVerdict(p.path("id"), input) }
        on(Endpoints.applyTrialVerdict) { input, p -> trials.applyVerdict(p.path("id"), input) }

        crud(Endpoints.vitals, Tables.vitalEntries, vitals::create, vitals::update)
        on(Endpoints.vitalsReport) { _, p -> vitals.report(p.query("from"), p.query("to")) }

        on(Endpoints.triggers) { _, p -> findings.triggers(findings.params(p)) }
        on(Endpoints.trigger) { _, p -> findings.trigger(p.path("key"), findings.params(p)) }
        on(Endpoints.dayAnalysis) { _, p ->
            val outcome = when (p.query("outcome") ?: "reaction") {
                "reaction" -> DayOutcome.REACTION
                "energy" -> DayOutcome.ENERGY
                else -> badRequest(ErrorCodes.VALIDATION, "outcome must be reaction or energy")
            }
            findings.days(findings.params(p), outcome)
        }

        on(Endpoints.profile) { _, _ -> profile.get() }
        on(Endpoints.saveProfile) { input, _ -> profile.put(input) }

        on(Endpoints.history) { _, p -> entries.history(p.path("table"), p.path("id")) }
    }
}
