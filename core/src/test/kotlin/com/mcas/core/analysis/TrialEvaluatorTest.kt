package com.mcas.core.analysis

import java.util.Random
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrialEvaluatorTest {
    @Test
    fun `the t distribution has the values of the tables`() {
        for ((p, df, expected) in listOf(
            Triple(0.975, 1, 12.7062), Triple(0.975, 2, 4.3027), Triple(0.975, 3, 3.1824), Triple(0.975, 4, 2.7764), Triple(0.975, 5, 2.5706),
            Triple(0.975, 10, 2.2281), Triple(0.975, 31, 2.0395), Triple(0.99, 7, 2.9980), Triple(0.95, 20, 1.7247), Triple(0.995, 60, 2.6603),
        )) {
            assertEquals(expected, StudentT.quantile(p, df), 0.0001, "$p, $df")
        }
        assertEquals(0.5, StudentT.cdf(0.0, 7), 1e-12)
        assertEquals(1.0, StudentT.cdf(1.3, 6) + StudentT.cdf(-1.3, 6), 1e-12)
    }

    // ---- A calendar by hand -----------------------------------------------------------------

    /** 90 days as usual with a few that differ now and then, the same ones for every test. */
    private class Calendar(val days: Int = 90, evenings: Boolean = true) {
        val energy = arrayOfNulls<Int>(days).also { for (day in it.indices) it[day] = listOf(1, 0, 1, 1, -1, 0, 1)[day % 7] }
        val thirst = arrayOfNulls<Int>(days)
        val night = arrayOfNulls<Int>(days)
        val complaints = arrayOfNulls<Int>(days)

        init {
            if (evenings) {
                for (day in 0 until days) {
                    thirst[day] = if (day % 11 == 3) 1 else 0
                    night[day] = if (day % 9 == 4) 1 else if (day % 17 == 0) -1 else 0
                    complaints[day] = if (day % 13 == 5) 1 else 0
                }
            }
        }

        fun series() = mapOf(Sign.ENERGY to energy, Sign.THIRST to thirst, Sign.NIGHT to night, Sign.COMPLAINTS to complaints)

        fun bad(days: IntRange) = days.forEach { energy[it] = -2; if (thirst[it] != null) { thirst[it] = 1; night[it] = 0; complaints[it] = 1 } }

        fun evaluator(vararg trials: TrialSpan, today: Int = days - 1) = TrialEvaluator(series(), trials.toList(), today)
    }

    @Test
    fun `clearly worse days are told, with the signs that say it`() {
        val calendar = Calendar()
        val trial = TrialSpan(60, 64)
        calendar.bad(60..65)
        val evaluator = calendar.evaluator(trial)
        val result = evaluator.compare(listOf(trial))
        assertEquals(TrialOutcome.WORSE, result.outcome)
        assertEquals(Sign.entries, result.signs)
        assertEquals(2, result.leading.size)
        assertTrue(Sign.NIGHT !in result.leading && Sign.NIGHT !in result.clear)
        assertEquals(1, result.trials)
        val energy = evaluator.numbers(trial).first { it.sign == Sign.ENERGY }
        assertEquals(6 to -2.0, energy.trial.days to energy.trial.mean, "five days and the one after")
        assertEquals(28, energy.around.days)
        val thirst = evaluator.numbers(trial).first { it.sign == Sign.THIRST }
        assertEquals(6, thirst.trial.more)
        // The day after the one after is left out, the sides are 46 to 59 and 67 to 80.
        assertEquals((46..59) + (67..80), evaluator.around(trial))

        // The other way round it is better.
        val good = Calendar().also { c -> (60..65).forEach { c.energy[it] = 3; c.thirst[it] = -1; c.night[it] = -1; c.complaints[it] = -1 } }
        assertEquals(TrialOutcome.BETTER, good.evaluator(trial).compare(listOf(trial)).outcome)
        assertEquals(TrialOutcome.NO_CLEAR_DIFFERENCE, Calendar().evaluator(trial).compare(listOf(trial)).outcome)
    }

    @Test
    fun `without evening answers the energy is compared`() {
        val calendar = Calendar(evenings = false)
        val trial = TrialSpan(60, 64)
        (60..65).forEach { calendar.energy[it] = -3 }
        val result = calendar.evaluator(trial).compare(listOf(trial))
        assertEquals(TrialOutcome.WORSE to listOf(Sign.ENERGY), result.outcome to result.signs)
        assertEquals(emptyList<Sign>() to emptyMap(), result.leading to result.clear, "there is only one")
    }

    @Test
    fun `it waits for the end of the trial and of the days after it`() {
        val calendar = Calendar(120)
        val trial = TrialSpan(60, 64)
        fun at(today: Int, vararg others: TrialSpan) = calendar.evaluator(trial, *others, today = today).compare(listOf(trial)).outcome
        assertEquals(TrialOutcome.RUNNING, at(64))
        assertEquals(TrialOutcome.WAITING, at(65))
        assertEquals(TrialOutcome.WAITING, at(80), "the last of fourteen days is not over")
        assertEquals(TrialOutcome.NO_CLEAR_DIFFERENCE, at(81))
        // The next trial ends the time after this one.
        val next = TrialSpan(74, 76)
        assertEquals(TrialOutcome.WAITING, at(73, next))
        assertEquals(TrialOutcome.NO_CLEAR_DIFFERENCE, at(74, next))
        assertEquals(TrialOutcome.TOO_FEW_DAYS, at(90, TrialSpan(70, 72)), "three days after it are too few")
    }

    @Test
    fun `days of other trials are nobody's usual ones, and days left out are no days of the trial`() {
        val calendar = Calendar(150)
        val trial = TrialSpan(60, 66, skipped = setOf(62, 66))
        val other = TrialSpan(48, 50)
        calendar.bad(48..52)
        calendar.bad(62..62)
        calendar.bad(67..67)
        val evaluator = calendar.evaluator(trial, other)
        assertEquals(listOf(60, 61, 63, 64, 65, 66), trial.days(Sign.ENERGY))
        assertEquals(listOf(61, 62, 64, 65, 66), trial.days(Sign.NIGHT), "every night after a day of the trial")
        assertEquals((46..47) + (53..59) + (68..81), evaluator.around(trial))
        assertEquals(TrialOutcome.NO_CLEAR_DIFFERENCE, evaluator.compare(listOf(trial)).outcome)
    }

    @Test
    fun `missing answers and a short calendar give no verdict`() {
        val trial = TrialSpan(60, 64)
        val gaps = Calendar().also { c -> listOf(60, 62, 64).forEach { day -> c.series().values.forEach { it[day] = null } } }
        assertEquals(TrialOutcome.GAPS, gaps.evaluator(trial).compare(listOf(trial)).outcome)
        val early = TrialSpan(16, 20)
        assertEquals(TrialOutcome.TOO_LITTLE_HISTORY, Calendar(40).also { it.bad(16..21) }.evaluator(early).compare(listOf(early)).outcome)
        // Later, with more days to measure by, the same trial can be told.
        assertEquals(TrialOutcome.WORSE, Calendar(90).also { it.bad(16..21) }.evaluator(early).compare(listOf(early)).outcome)
    }

    @Test
    fun `trials of the same thing are told together`() {
        // Each of them alone is within what happens anyway.
        val calendar = Calendar(150)
        val trials = listOf(TrialSpan(60, 62), TrialSpan(82, 84), TrialSpan(104, 106))
        for (trial in trials) for (day in trial.start..trial.end + 1) {
            calendar.energy[day] = if (day > trial.end) 1 else -1
            calendar.thirst[day] = 0
            calendar.night[day] = 0
            calendar.complaints[day] = 0
        }
        val evaluator = calendar.evaluator(*trials.toTypedArray())
        for (trial in trials) assertEquals(TrialOutcome.NO_CLEAR_DIFFERENCE, evaluator.compare(listOf(trial)).outcome)
        val together = evaluator.compare(trials)
        assertEquals(TrialOutcome.WORSE to 3, together.outcome to together.trials)
    }

    // ---- Calibration ------------------------------------------------------------------------

    /** How a person answers: signs that go together, last for days ([phi]) and differ from usual more or less often. */
    private data class Person(val phi: Double, val more: Double = 1.0, val less: Double = 1.3, val missing: Double = 0.1, val missingWhenQuiet: Double = 0.0)

    private data class Plan(val history: Int, val repeats: Int, val days: Int = 5, val space: Int = 14, val skipped: Int = 0)

    private class Rates(val decided: Double, val any: Double, val judged: Int)

    /** Shares of simulated journals in which the trials are told apart; [effect] is added to energy, thirst, night and complaints. */
    private fun simulate(person: Person, plan: Plan, effect: DoubleArray, runs: Int, seed: Long): Rates {
        val random = Random(seed)
        var decided = 0
        var any = 0
        var judged = 0
        repeat(runs) {
            val trials = ArrayList<TrialSpan>()
            var start = plan.history
            repeat(plan.repeats) {
                val skipped = (start + 1 until start + plan.days).shuffled(random).take(plan.skipped).toSet()
                trials += TrialSpan(start, start + plan.days - 1, skipped)
                start += plan.days + TrialEvaluator.AFTER + plan.space
            }
            val today = trials.last().last!! + TrialEvaluator.GAP + TrialEvaluator.SIDE + 1
            val on = Sign.entries.map { sign -> trials.flatMap { it.days(sign) }.toSet() }
            val series = Sign.entries.associateWith { arrayOfNulls<Int>(today + 1) }
            val state = DoubleArray(4) { random.nextGaussian() }
            for (day in 0..today) {
                val common = random.nextGaussian()
                val said = IntArray(4) { i ->
                    val push = sqrt(0.65) * random.nextGaussian() + sqrt(0.35) * common
                    state[i] = person.phi * state[i] + sqrt(1 - person.phi * person.phi) * push
                    val value = sqrt(0.7) * state[i] + sqrt(0.3) * random.nextGaussian()
                    val shift = if (day in on[i]) effect[i] else 0.0
                    if (i == 0) (-0.3 - 1.3 * value + shift).roundToInt().coerceIn(-3, 3) else if (value + shift > person.more) 1 else if (value + shift < -person.less) -1 else 0
                }
                val quiet = said[0] >= 0 && said.drop(1).all { it == 0 }
                if (random.nextDouble() < person.missing + if (quiet) person.missingWhenQuiet else 0.0) continue
                Sign.entries.forEachIndexed { i, sign -> series.getValue(sign)[day] = said[i] }
            }
            val result = TrialEvaluator(series, trials, today).compare(trials)
            if (result.outcome in setOf(TrialOutcome.GAPS, TrialOutcome.TOO_LITTLE_HISTORY)) return@repeat
            judged++
            if (result.outcome != TrialOutcome.NO_CLEAR_DIFFERENCE) decided++
            if (result.outcome != TrialOutcome.NO_CLEAR_DIFFERENCE || result.clear.isNotEmpty()) any++
        }
        return Rates(decided / judged.toDouble(), any / judged.toDouble(), judged)
    }

    private val none = doubleArrayOf(0.0, 0.0, 0.0, 0.0)

    /** One step less energy, and clearly more often thirst, bad nights and complaints. */
    private val moderate = doubleArrayOf(-1.0, 1.0, 0.6, 0.6)

    @Test
    fun `no more than 10 percent of trials see a difference that is not there`() {
        val runs = System.getenv("TRIAL_RUNS")?.toInt() ?: 200
        val calm = Person(0.3)
        val flares = Person(0.7)
        val cases = listOf(
            calm to Plan(45, 1), flares to Plan(90, 1), flares to Plan(365, 1), calm to Plan(90, 3), flares to Plan(180, 3), flares to Plan(180, 2, space = 6),
            // Signs that hardly ever differ, quiet days that nobody writes down, short and long trials, days left out.
            Person(0.7, more = 2.2, less = 9.0) to Plan(180, 1), Person(0.3, more = 1.6, less = 2.2) to Plan(365, 2), Person(0.7, more = 0.5, less = 0.8) to Plan(180, 3),
            Person(0.7, missing = 0.05, missingWhenQuiet = 0.25) to Plan(180, 1), flares to Plan(90, 1, days = 3), calm to Plan(90, 1, days = 14), flares to Plan(90, 1, days = 7, skipped = 2),
        )
        for ((person, plan) in cases) {
            val rates = simulate(person, plan, none, runs, 77)
            println("$person $plan: ${(rates.decided * 100).roundToInt()} % decided, ${(rates.any * 100).roundToInt()} % any of ${rates.judged}")
            assertTrue(rates.judged > runs / 3, "$person $plan: only ${rates.judged} judged")
            // Three standard errors above ten percent.
            assertTrue(rates.any <= 0.1 + 3 * sqrt(0.09 / rates.judged), "$person $plan: ${rates.any}")
        }
    }

    @Test
    fun `a moderate difference is found more often the more trials there are`() {
        val found = (1..3).map { simulate(Person(0.3), Plan(90, it), moderate, 200, 5).decided }
        println("found: $found")
        assertTrue(found[0] in 0.2..0.55 && found[1] > 0.45 && found[2] > 0.65, "$found")
    }
}
