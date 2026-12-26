package com.mcas.core.contract

import com.mcas.core.Ids
import com.mcas.core.analysis.DayOutcome
import com.mcas.core.analysis.Window
import com.mcas.core.api.McasJson
import com.mcas.core.service.FindingsService
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals

/**
 * What stands out in a diary made up by rule (ADR 0026) has to be the same on every database and in every runtime, down to the
 * last number. In it a flush follows tomato more often than anything else, and little energy follows a day of stress; all the rest
 * is chance. It has something of everything the analysis reads, also what is missing: days without entries, and a first month in which
 * the evenings were not answered.
 */
object FindingsContract {
    /** What was found when it was recorded; the server's `CoreContractTest` rewrites it with UPDATE_GOLDEN=1. */
    const val TRANSCRIPT = "/contract/findings.txt"

    /** Long enough for something to stand out, short enough for every run. */
    private const val DAYS = 160
    private val ZONE = ZoneId.of("Europe/Berlin")
    private val LAST = LocalDate.parse("2026-11-20")

    /** The evening of the last day. */
    private val now = LAST.atTime(21, 0).atZone(ZONE).toInstant().toEpochMilli()

    val case = ContractCase("the same stands out in the same diary, down to the last number") { db ->
        assertEquals(recorded(), transcript(db), "core finds something else on this database")
        // Whatever was recorded: these two have to be found, and first of all.
        val findings = findings(db)
        val food = findings.triggers(findings.params(null, null)).candidates.first()
        assertEquals("food:${id(FOOD, 0)}" to "SUSPICIOUS", food.key to food.category)
        val feature = findings.days(findings.params(null, null), DayOutcome.ENERGY).features.first()
        assertEquals(Triple(id(TAG, 0), 1, "SUSPICIOUS"), Triple(feature.refId, feature.lag, feature.category))
    }

    fun recorded(): String = CoreContract.resource(TRANSCRIPT)

    /** Fills [db] (migrated, no rows) and returns what stands out in it. */
    fun transcript(db: SqlDatabase): String {
        fill(db, DAYS)
        val findings = findings(db)
        val out = StringBuilder()
        for (window in listOf(Window.H0_8, Window.H0_24, Window.H24_72)) {
            val report = findings.triggers(findings.params(null, null, window = window.key))
            out.append("\n## triggers ${window.key} h\n").append(McasJson.encodeToString(report.copy(candidates = emptyList()))).append('\n')
            for (candidate in report.candidates) out.append(McasJson.encodeToString(candidate)).append('\n')
        }
        out.append("\n## tomato\n").append(McasJson.encodeToString(findings.trigger("food:${id(FOOD, 0)}", findings.params(null, null)))).append('\n')
        for (outcome in DayOutcome.entries) {
            val report = findings.days(findings.params(null, null), outcome)
            out.append("\n## days ${outcome.name}\n").append(McasJson.encodeToString(report.copy(features = emptyList()))).append('\n')
            for (feature in report.features) out.append(McasJson.encodeToString(feature)).append('\n')
        }
        return out.toString()
    }

    /** The analysis over a diary [fill] made. */
    fun findings(db: SqlDatabase) = FindingsService(db, ZONE, { now })

    /**
     * A diary of the last [days] days in one go: three meals a day, drinks, nights, the energy and an answer every evening, some stress, a new
     * medication halfway, another one as needed, and a food that was only eaten as part of a trial.
     */
    fun fill(db: SqlDatabase, days: Int): Unit = db.write { sql ->
        val store = RowStore({ now })
        fun put(spec: TableSpec, id: String, vararg values: Pair<String, Any?>, foods: List<String>? = null) {
            store.put(sql, spec, Values.complete(spec, mapOf("id" to id, *values), null, now), "contract", foodIds = foods)
        }
        FOODS.forEachIndexed { i, name -> put(Tables.foodItems, id(FOOD, i), "name" to name, "isHistamineRich" to (i % 5 == 0)) }
        put(Tables.symptomDefs, id(SYMPTOM, 0), "name" to "Flush", "organSystem" to "SKIN")
        put(Tables.tags, id(TAG, 0), "name" to "Stress", "category" to "TRIGGER")
        put(Tables.tags, id(TAG, 1), "name" to "Spazieren", "category" to "ACTIVITY")
        put(Tables.medicationDefs, id(MEDICATION, 0), "name" to "Cetirizin")
        put(Tables.medicationDefs, id(MEDICATION, 1), "name" to "Dimetinden", "asNeeded" to true)
        val first = LAST.minusDays(days - 1L)
        put(Tables.foodItems, id(FOOD, FOODS.size), "name" to "Quinoa")
        put(
            Tables.trials, id(TRIAL, 0), "kind" to "FOOD", "foodItemId" to id(FOOD, FOODS.size), "time" to "12:30", "startDate" to first.plusDays(days * 3 / 4L).toString(),
            "endDate" to first.plusDays(days * 3 / 4L + 5).toString(), "skippedDates" to listOf(first.plusDays(days * 3 / 4L + 2).toString()),
        )
        put(Tables.medicationSchedules, id(PHASE, 0), "medicationDefId" to id(MEDICATION, 0), "startDate" to first.plusDays(days / 2L).toString(), "timesPerDay" to 1)
        val chance = Chance(20261120)
        var stressed = false
        for (d in 0 until days) {
            val date = first.plusDays(d.toLong())
            fun at(hour: Int, minute: Int) = date.atTime(LocalTime.of(hour, minute)).atZone(ZONE).toInstant().toEpochMilli()
            var complaints = 0
            // Now and then nothing at all was entered.
            if (chance.next() < 0.06) {
                stressed = false
                continue
            }
            MEALS.forEachIndexed { m, hour ->
                val time = at(hour, chance.below(50))
                // Tomato in about every sixth meal, two more foods of the rest.
                val foods = linkedSetOf<Int>()
                if (chance.next() < 0.17) foods += 0
                while (foods.size < 3) foods += 1 + chance.below(FOODS.size - 1)
                put(Tables.mealEntries, id(MEAL, d * 3 + m), "date" to date.toString(), "timestamp" to time, "preparation" to if (chance.next() < 0.2) "LEFTOVER" else null, foods = foods.map { id(FOOD, it) })
                if (chance.next() < if (0 in foods) 0.55 else 0.08) {
                    val onset = time + (30 + chance.below(150)) * 60_000L
                    put(Tables.symptomEntries, id(ONSET, d * 3 + m), "date" to date.toString(), "timestamp" to onset, "symptomDefId" to id(SYMPTOM, 0), "severity" to 2 + chance.below(2))
                    complaints = 1
                    if (chance.next() < 0.4) put(Tables.medicationEntries, id(INTAKE, d * 3 + m), "date" to date.toString(), "timestamp" to onset + 600_000, "medicationDefId" to id(MEDICATION, 1))
                    if (chance.next() < 0.1) put(Tables.episodes, id(EPISODE, d * 3 + m), "date" to date.toString(), "startTime" to onset, "endTime" to onset + 3_600_000, "grade" to 3)
                }
            }
            repeat(3 + chance.below(3)) { n ->
                put(Tables.drinkEntries, id(DRINK, d * 8 + n), "date" to date.toString(), "timestamp" to at(9 + 2 * n, 10), "volumeMl" to 200 + 50 * chance.below(5), "isNight" to false)
            }
            repeat(chance.below(3)) { n ->
                val wake = date.plusDays(1).atTime(LocalTime.of(2 + 2 * n, chance.below(60))).atZone(ZONE).toInstant().toEpochMilli()
                put(Tables.nightEntries, id(NIGHT, d * 3 + n), "date" to date.toString(), "wakeTime" to wake, "drinkVolumeMl" to if (chance.next() < 0.5) 150 else null)
            }
            val energy = if (stressed) -1 - chance.below(2) else if (chance.next() < 0.15) -1 else chance.below(3)
            // In the first month without the answers of the evening, and often without the log.
            val begun = d >= 30
            if (begun || chance.next() < 0.6) {
                put(
                    Tables.dailyLogs, Ids.dailyLogId(date.toString()), "date" to date.toString(), "energyLevel" to energy, "sleepStartTime" to at(22, chance.below(60)),
                    "thirst" to if (begun) chance.below(2) else null, "nightRating" to if (begun) chance.below(2) else null, "complaints" to if (begun) complaints else null,
                )
            }
            stressed = chance.next() < 0.2
            // Every other one without a time: those only count for whole days.
            if (stressed) put(Tables.dayTags, id(DAY_TAG, d * 2), "date" to date.toString(), "tagId" to id(TAG, 0), "timestamp" to if (d % 2 == 0) at(16, 0) else null)
            if (chance.next() < 0.4) put(Tables.dayTags, id(DAY_TAG, d * 2 + 1), "date" to date.toString(), "tagId" to id(TAG, 1), "timestamp" to at(17, 30))
        }
    }

    /** Made-up chance that is the same everywhere. */
    private class Chance(private var state: Long) {
        fun next(): Double {
            state = (state * 1_103_515_245 + 12_345) and 0x7fffffff
            return state / 2_147_483_648.0
        }

        fun below(n: Int): Int = (next() * n).toInt()
    }

    private fun id(kind: Int, n: Int): String = String.format(Locale.ROOT, "%08x-0000-4000-8000-%012d", kind, n)

    private val FOODS = listOf("Tomate", "Reis", "Hafer", "Birne", "Zucchini", "Parmesan", "Lachs", "Butter", "Kartoffel", "Möhre", "Spinat", "Brot", "Apfel", "Huhn")
    private val MEALS = listOf(8, 13, 19)
    private const val FOOD = 1
    private const val SYMPTOM = 2
    private const val TAG = 3
    private const val MEDICATION = 4
    private const val PHASE = 5
    private const val MEAL = 6
    private const val ONSET = 7
    private const val DAY_TAG = 8
    private const val DRINK = 9
    private const val NIGHT = 10
    private const val INTAKE = 11
    private const val EPISODE = 12
    private const val TRIAL = 13
}
