package com.mcas.server

import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private val zone = ZoneId.of("Europe/Berlin")
private val start = LocalDate.of(2026, 11, 10)

internal fun at(date: LocalDate, time: String) = date.atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()

/** Runs [block] on an empty database, early in the morning of day 1. */
internal fun trials(block: TrialWorld.() -> Unit) {
    val clock = TestClock(at(start, "06:00"))
    withServices(clock) { services, _ -> TrialWorld(services, clock).block() }
}

/** What tests of trials (ADR 0025) need: a food, a medication, days by their number and a clock. Day 1 is the first of the first trial. */
internal class TrialWorld(val services: Services, val clock: TestClock) {
    val oats = services.entries.createFood(FoodInput("Haferflocken")).id
    val famotidine = services.entries.createMedicationDef(MedicationDefInput("Famotidin", "mg", 20.0)).id

    fun day(n: Int): LocalDate = start.plusDays(n - 1L)

    fun at(n: Int, time: String): Long = at(day(n), time)

    fun goTo(n: Int, time: String = "06:00") = clock.advance(at(n, time) - clock.now())

    fun food(from: Int = 1, to: Int = 5, id: String? = null, confirmed: Boolean = false, time: String? = "08:00") = TrialInput(
        "FOOD", foodItemId = oats, startDate = "${day(from)}", endDate = "${day(to)}", amount = "1 Portion", time = time, id = id, start = TrialStartInput(confirmed),
    )

    fun habit(from: Int = 1, to: Int = 5, title: String = "Spazieren", confirmed: Boolean = false) =
        TrialInput("HABIT", title = title, startDate = "${day(from)}", endDate = "${day(to)}", start = TrialStartInput(confirmed))

    fun dose(from: Int = 1, to: Int = 5, dose: Double = 40.0, times: List<String>? = null) =
        TrialInput("DOSE", medicationDefId = famotidine, dose = dose, times = times, startDate = "${day(from)}", endDate = "${day(to)}", start = TrialStartInput())

    fun omit(from: Int = 1, to: Int = 5) =
        TrialInput("OMIT", medicationDefId = famotidine, startDate = "${day(from)}", endDate = "${day(to)}", start = TrialStartInput())

    fun new(from: Int = 1, to: Int = 14, dose: Double = 10.0, times: List<String> = listOf("22:00"), confirmed: Boolean = false, everyDays: Int? = null) = TrialInput(
        "MEDICATION", medicationDefId = famotidine, dose = dose, times = times, everyDays = everyDays, startDate = "${day(from)}", endDate = "${day(to)}", start = TrialStartInput(confirmed),
    )

    fun regularly(times: List<String> = listOf("08:00", "20:00"), everyDays: Int = 1, from: LocalDate = LocalDate.of(2026, 1, 1)) =
        services.schedules.create(ScheduleInput(famotidine, "$from", dose = 20.0, times = times, everyDays = everyDays, countsFrom = at(from, "00:00")))

    fun regularlyFrom(n: Int) = regularly(from = day(n))

    fun reaction(n: Int, time: String, grade: Int = 3, end: Long? = null, suspects: List<String> = emptyList()) =
        services.entries.createEpisode(EpisodeInput("${day(n)}", at(n, time), endTime = end, grade = grade, suspectedFoodIds = suspects))

    fun symptom(n: Int, time: String, organ: String, severity: Int = 1) = services.entries.createSymptomEntry(
        SymptomEntryInput("${day(n)}", at(n, time), symptomDefId = services.entries.catalog().symptoms.first { it.organSystem == organ }.id, severity = severity),
    )

    fun eat(n: Int, time: String, food: String = oats) = services.entries.createMeal(MealInput("${day(n)}", at(n, time), foodIds = listOf(food)))

    fun group() = services.trials.list().single()

    /** The trials of day [n]. */
    fun on(n: Int) = services.days.detail("${day(n)}").trials

    fun done(n: Int) = on(n).single().done

    /** The doses that count on day [n]. */
    fun taken(n: Int) = services.days.detail("${day(n)}").standing.map { if (it.taken) it.dose else null }

    /** The same with their times, "08:00 20.0"; "08:00" if it was left out. */
    fun intakes(n: Int) = services.days.detail("${day(n)}").standing.map { if (it.taken) "${it.time} ${it.dose}" else it.time }

    /** Every day from [from] to [to]: as usual, or worse in everything. */
    fun answer(from: Int, to: Int, worse: Boolean = false) = (from..to).forEach { n ->
        val energy = if (worse) -2 else listOf(1, 0, 1, 1, -1, 0, 1)[Math.floorMod(n, 7)]
        services.entries.patchDailyLog("${day(n)}", buildJsonObject { put("energyLevel", JsonPrimitive(energy)) })
        val mark = if (worse) 1 else 0
        services.evenings.answer("${day(n)}", EveningInput(if (worse || Math.floorMod(n, 11) == 0) 1 else 0, mark, if (worse || Math.floorMod(n, 13) == 0) 1 else 0))
    }
}
