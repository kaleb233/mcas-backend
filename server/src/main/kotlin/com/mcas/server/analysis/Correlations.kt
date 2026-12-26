package com.mcas.server.analysis

import com.mcas.core.analysis.AnalysisData
import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Stats
import org.apache.commons.math3.distribution.NormalDistribution

class DailySeries(val key: String, val values: Array<Double?>, val outcome: Boolean)

class CorrelationResult(
    val x: String,
    val y: String,
    /** 0 = same day, 1 = [x] on the day before [y]. */
    val lag: Int,
    val n: Int,
    val nEff: Double,
    val rho: Double,
    val low: Double,
    val high: Double,
    /** Interval excludes 0 even after correcting for the number of pairs tested. */
    val robust: Boolean,
)

/**
 * Spearman correlations between daily series after removing slow trends (28-day rolling median),
 * with intervals that account for autocorrelation (effective n). Same-day pairs cannot tell cause
 * from effect; previous-day pairs (lag 1) at least have the order right.
 */
object Correlations {
    const val MIN_PAIRS = 20
    private val REDUNDANT = setOf(setOf("burden", "reactions"))

    fun series(data: AnalysisData, sources: Set<ReactionSource>, minSeverity: Int): List<DailySeries> {
        val days = data.days
        val reactionsPerDay = IntArray(days)
        data.reactions(sources, minSeverity).forEach { reaction ->
            data.dayOf(reaction.start).takeIf { it in 0 until days }?.let { reactionsPerDay[it]++ }
        }
        val untimed = data.untimedDays(sources)
        val mealsPerDay = IntArray(days)
        val histamineMeals = IntArray(days)
        val knownPreparation = IntArray(days)
        val leftovers = IntArray(days)
        for (meal in data.meals) {
            mealsPerDay[meal.day]++
            if (meal.foods.any { data.foods[it]?.histamine == true }) histamineMeals[meal.day]++
            if (meal.preparation != null) {
                knownPreparation[meal.day]++
                if (meal.preparation == "LEFTOVER") leftovers[meal.day]++
            }
        }
        val rescue = IntArray(days)
        val hasRescueMedication = data.medications.values.any { it.asNeeded }
        data.meds.forEach { if (data.medications[it.medicationId]?.asNeeded == true) rescue[it.day]++ }

        fun observed(day: Int) = data.observed[day]
        val list = listOf(
            DailySeries("energy", Array(days) { data.logs[it]?.energy?.toDouble() }, outcome = true),
            DailySeries("burden", Array(days) { data.burden[it]?.toDouble() }, outcome = true),
            DailySeries(
                "reactions",
                Array(days) { if (observed(it)) (reactionsPerDay[it] + if (reactionsPerDay[it] == 0 && untimed[it]) 1 else 0).toDouble() else null },
                outcome = true,
            ),
            DailySeries("fluid", Array(days) { data.fluid[it]?.toDouble() }, outcome = false),
            DailySeries("nightWakes", Array(days) { data.wakes(it)?.toDouble() }, outcome = false),
            DailySeries("bedtime", Array(days) { data.bedtimeMinutes(it) }, outcome = false),
            DailySeries("weight", Array(days) { data.logs[it]?.weightMorning }, outcome = false),
            // An outcome, so "fluid on the day before → resting pulse" is tested as well.
            DailySeries("restingHr", data.restingHr.copyOf(), outcome = true),
            DailySeries("systolic", data.restingSystolic.copyOf(), outcome = false),
            DailySeries("urineSg", Array(days) { data.logs[it]?.urineSg }, outcome = false),
            DailySeries("urineVolume", Array(days) { data.logs[it]?.urineVolume?.toDouble() }, outcome = false),
            DailySeries(
                "histamineShare",
                Array(days) { if (mealsPerDay[it] >= 2) histamineMeals[it].toDouble() / mealsPerDay[it] else null },
                outcome = false,
            ),
            DailySeries(
                "leftoverShare",
                Array(days) { if (knownPreparation[it] >= 1) leftovers[it].toDouble() / knownPreparation[it] else null },
                outcome = false,
            ),
        ) + if (hasRescueMedication) {
            listOf(DailySeries("rescueMeds", Array(days) { if (observed(it)) rescue[it].toDouble() else null }, outcome = false))
        } else {
            emptyList()
        }
        // Counted after removing the trend: sparse series lose values there and would only add empty rows.
        return list.filter { series -> CorrelationStats.detrend(series.values).count { it != null } >= MIN_PAIRS }
    }

    fun compute(series: List<DailySeries>): List<CorrelationResult> {
        val residuals = series.associate { it.key to CorrelationStats.detrend(it.values) }
        val autocorrelation = residuals.mapValues { (_, values) -> CorrelationStats.lag1(values) }

        data class Pair(val x: DailySeries, val y: DailySeries, val lag: Int)
        val pairs = mutableListOf<Pair>()
        for (i in series.indices) for (j in i + 1 until series.size) {
            if (setOf(series[i].key, series[j].key) !in REDUNDANT) pairs += Pair(series[i], series[j], 0)
        }
        for (x in series) for (y in series.filter { it.outcome }) {
            if (x !== y && setOf(x.key, y.key) !in REDUNDANT) pairs += Pair(x, y, 1)
        }

        val raw = pairs.mapNotNull { pair ->
            val xs = residuals.getValue(pair.x.key)
            val ys = residuals.getValue(pair.y.key)
            val a = ArrayList<Double>()
            val b = ArrayList<Double>()
            for (day in pair.lag until ys.size) {
                val x = xs[day - pair.lag] ?: continue
                val y = ys[day] ?: continue
                a += x
                b += y
            }
            if (a.size < MIN_PAIRS) return@mapNotNull null
            val rho = CorrelationStats.spearman(a.toDoubleArray(), b.toDoubleArray()) ?: return@mapNotNull null
            val nEff = CorrelationStats.effectiveN(a.size, autocorrelation.getValue(pair.x.key), autocorrelation.getValue(pair.y.key))
            Triple(pair, a.size, rho to nEff)
        }
        val tested = raw.size
        val strict = if (tested > 0) NormalDistribution().inverseCumulativeProbability(1 - 0.025 / tested) else 1.96
        return raw.map { (pair, n, values) ->
            val (rho, nEff) = values
            val (low, high) = CorrelationStats.correlationInterval(rho, nEff)
            val (strictLow, strictHigh) = CorrelationStats.correlationInterval(rho, nEff, strict)
            CorrelationResult(
                x = pair.x.key,
                y = pair.y.key,
                lag = pair.lag,
                n = n,
                nEff = Stats.round(nEff, 1),
                rho = Stats.round(rho, 3),
                low = Stats.round(low, 3),
                high = Stats.round(high, 3),
                robust = strictLow > 0 || strictHigh < 0,
            )
        }
    }
}
