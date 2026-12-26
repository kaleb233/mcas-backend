package com.mcas.core.analysis

import kotlin.math.max

enum class DayOutcome { REACTION, ENERGY }

enum class DayFeatureKind { FOOD, PREPARATION, TAG, NIGHT_WAKES, LATE_BEDTIME, LOW_FLUID }

/**
 * A day-level exposure. [exposure] holds per day the offset (ms after local midnight) of its
 * first occurrence, or one of [ABSENT], [UNTIMED], [UNKNOWN].
 */
class DayFeature(val key: String, val kind: DayFeatureKind, val refId: String, val lag: Int, val exposure: LongArray) {
    companion object {
        const val ABSENT = Long.MIN_VALUE
        const val UNKNOWN = Long.MIN_VALUE + 1
        const val UNTIMED = -1L
    }
}

class DayResult(val feature: DayFeature, val tally: Tally, val category: Category, val severe: Boolean) {
    val ratio: Double? = if (tally.expected > 0) tally.observed / tally.expected else null

    /** Worked out once: the results are sorted by it. */
    val ratioInterval: Pair<Double, Double>? =
        if (tally.expected > 0) Stats.poissonInterval(tally.observed).let { (lo, hi) -> lo / tally.expected to hi / tally.expected } else null
    val excessRiskUpper: Double? =
        if (tally.n == 0) null else (Stats.poissonUpper(tally.observed) - tally.expected).div(tally.n).coerceIn(0.0, 1.0)
}

class DayReport(
    val engine: DayEngine,
    val results: List<DayResult>,
    val threshold: Double?,
    val shifts: Int,
    val chanceWatch: Double,
)

/**
 * Good vs. bad days: is a day (lag 0) or the day before (lag 1) with a feature more often bad
 * than comparable days without it? Comparable = same block and same state of the previous day
 * ("yesterday was bad" is a stratum, not a candidate). Lag-0 exposures only count when they came
 * before the day's first reaction; quiet days get a cutoff drawn from the real first-reaction
 * times so both groups are treated alike. Decided like triggers: bad days are moved by whole days.
 */
class DayEngine(
    val data: AnalysisData,
    val outcome: DayOutcome,
    val sources: Set<ReactionSource>,
    val minSeverity: Int,
) {
    private val days = data.days
    val blocks: List<Block> = Blocks.compute(data)
    private val blockOfDay = Blocks.blockOfDay(blocks, days)
    private val blockLevel = IntArray(blocks.size) { data.stretches.level(blocks[it].start) }
    private val known = BooleanArray(days)
    private val bad = BooleanArray(days)
    private val cutoff = LongArray(days)
    val features: List<DayFeature>

    init {
        when (outcome) {
            DayOutcome.REACTION -> {
                val firstOnset = LongArray(days) { -1 }
                for (reaction in data.reactions(sources, minSeverity)) {
                    val day = data.dayOf(reaction.start)
                    if (day !in 0 until days) continue
                    val offset = reaction.start - data.dayStart[day]
                    if (firstOnset[day] < 0 || offset < firstOnset[day]) firstOnset[day] = offset
                }
                val untimed = data.untimedDays(sources)
                val pool = firstOnset.filter { it >= 0 }.sorted()
                for (day in 0 until days) {
                    known[day] = data.observed[day]
                    bad[day] = firstOnset[day] >= 0 || untimed[day]
                    cutoff[day] = when {
                        firstOnset[day] >= 0 -> firstOnset[day]
                        bad[day] -> -1
                        pool.isEmpty() -> DEFAULT_CUTOFF
                        else -> pool[((day.toLong() * 7919) % pool.size).toInt()]
                    }
                }
            }
            DayOutcome.ENERGY -> for (day in 0 until days) {
                val energy = data.logs[day]?.energy
                known[day] = energy != null
                bad[day] = energy != null && energy <= -1
                cutoff[day] = FULL_DAY
            }
        }
        features = buildFeatures()
    }

    val analysedDays: Int get() = (0 until days).count { data.observed[it] && known[it] }
    val badDays: Int get() = (0 until days).count { data.observed[it] && known[it] && bad[it] }

    private fun buildFeatures(): List<DayFeature> {
        val result = mutableListOf<DayFeature>()
        fun both(key: String, kind: DayFeatureKind, refId: String, exposure: LongArray) {
            result += DayFeature(key, kind, refId, 0, exposure)
            result += DayFeature(key, kind, refId, 1, exposure)
        }
        fun absent() = LongArray(days) { DayFeature.ABSENT }
        fun earliest(array: LongArray, day: Int, offset: Long) {
            if (array[day] == DayFeature.ABSENT || array[day] == DayFeature.UNTIMED || offset < array[day]) array[day] = offset
        }

        val foods = LinkedHashMap<String, LongArray>()
        val preparations = LinkedHashMap<String, LongArray>()
        for (meal in data.meals) {
            val offset = meal.time - data.dayStart[meal.day]
            for (food in meal.foods) earliest(foods.getOrPut(food) { absent() }, meal.day, offset)
            meal.preparation?.takeIf { it in TriggerEngine.PREPARATIONS }?.let { earliest(preparations.getOrPut(it) { absent() }, meal.day, offset) }
        }
        for ((day, food) in data.untimedFoods) foods.getOrPut(food) { absent() }.let { if (it[day] == DayFeature.ABSENT) it[day] = DayFeature.UNTIMED }
        foods.forEach { (id, exposure) -> both("food:$id", DayFeatureKind.FOOD, id, exposure) }
        preparations.forEach { (id, exposure) -> both("prep:$id", DayFeatureKind.PREPARATION, id, exposure) }

        val tags = LinkedHashMap<String, LongArray>()
        for (tag in data.tagObs) {
            val array = tags.getOrPut(tag.tagId) { absent() }
            val time = tag.time
            if (time == null) {
                if (array[tag.day] == DayFeature.ABSENT) array[tag.day] = DayFeature.UNTIMED
            } else {
                earliest(array, tag.day, time - data.dayStart[tag.day])
            }
        }
        tags.forEach { (id, exposure) -> both("tag:$id", DayFeatureKind.TAG, id, exposure) }

        val wakes = LongArray(days) { day -> data.wakes(day)?.let { if (it >= 2) 0 else DayFeature.ABSENT } ?: DayFeature.UNKNOWN }
        if (wakes.any { it == 0L }) result += DayFeature("night:wakes", DayFeatureKind.NIGHT_WAKES, "wakes", 0, wakes)

        val bedtimes = Array(days) { day -> data.bedtimeMinutes(day) }
        val bedtimeValues = bedtimes.filterNotNull()
        if (bedtimeValues.size >= MIN_REFERENCE_DAYS) {
            val late = Stats.upperQuantile(bedtimeValues.toDoubleArray(), 0.75)
            val exposure = LongArray(days) { day -> bedtimes[day]?.let { if (it > late) 0 else DayFeature.ABSENT } ?: DayFeature.UNKNOWN }
            if (exposure.any { it == 0L }) result += DayFeature("sleep:late", DayFeatureKind.LATE_BEDTIME, "late", 0, exposure)
        }

        val fluidValues = data.fluid.filterNotNull()
        if (fluidValues.size >= MIN_REFERENCE_DAYS) {
            val sorted = fluidValues.sorted()
            val low = sorted[(sorted.size * 0.25).toInt().coerceAtMost(sorted.size - 1)]
            val exposure = LongArray(days) { day -> data.fluid[day]?.let { if (it < low) 0 else DayFeature.ABSENT } ?: DayFeature.UNKNOWN }
            if (exposure.any { it == 0L }) result += DayFeature("fluid:low", DayFeatureKind.LOW_FLUID, "low", 1, exposure)
        }
        return result
    }

    /**
     * Foods, preparations and tags that something severe came after, or something of the airways or the circulation (ADR 0008): within 24 hours, and
     * a reaction of grade ≥ 3 until the end of the next day, as far as the day before counts here. What has no time may have been at any time of
     * its day. Nights, bedtimes and fluids are nothing to try once more.
     */
    private val severe: Set<String> by lazy {
        val critical = data.critical + data.untimedCritical + data.reactions(sources, minSeverity).mapNotNull { Safety.Moment.beginning(it) }
        val keys = HashSet<String>()
        fun check(key: String, day: Int, from: Long, until: Long = from) {
            if (key in keys) return
            val nextDayEnds = data.dayStart[minOf(day + 2, days)] - 1
            if (critical.any { it.follows(from, until + Safety.CRITICAL_WINDOW_MS) } || data.severe.any { it.follows(from, nextDayEnds) }) keys += key
        }
        fun check(key: String, day: Int) = check(key, day, data.dayStart[day], data.dayStart[day + 1] - 1)
        for (meal in data.meals) {
            meal.foods.forEach { check("food:$it", meal.day, meal.time) }
            meal.preparation?.let { check("prep:$it", meal.day, meal.time) }
        }
        for ((day, food) in data.untimedFoods) check("food:$food", day)
        for (tag in data.tagObs) if (tag.time != null) check("tag:${tag.tagId}", tag.day, tag.time) else check("tag:${tag.tagId}", tag.day)
        keys
    }

    private fun exposed(feature: DayFeature, day: Int, cut: Long): Boolean? {
        if (feature.lag == 1) {
            if (day == 0 || !data.observed[day - 1]) return null
            val value = feature.exposure[day - 1]
            return when (value) {
                DayFeature.UNKNOWN -> null
                DayFeature.ABSENT -> false
                else -> true
            }
        }
        val value = feature.exposure[day]
        return when {
            value == DayFeature.UNKNOWN -> null
            value == DayFeature.ABSENT -> false
            value == DayFeature.UNTIMED -> if (cut >= FULL_DAY) true else null
            cut < 0 -> null
            else -> value < cut
        }
    }

    private val observedDays = ObservedDays(data)

    fun evaluate(shift: Int, only: Collection<DayFeature> = features): Map<DayFeature, Tally> {
        val cells = blocks.size * 3
        val outcomeOf = IntArray(days) { day -> observedDays.shift(day, -shift) }
        val previous = IntArray(days) { day ->
            if (day == 0 || !data.observed[day - 1]) 2
            else outcomeOf[day - 1].let { if (!known[it]) 2 else if (bad[it]) 1 else 0 }
        }
        val result = HashMap<DayFeature, Tally>(only.size * 2)
        val totalN = IntArray(cells)
        val totalY = IntArray(cells)
        val ownN = IntArray(cells)
        val ownY = IntArray(cells)
        for (feature in only) {
            totalN.fill(0)
            totalY.fill(0)
            ownN.fill(0)
            ownY.fill(0)
            for (day in 0 until days) {
                val source = outcomeOf[day]
                if (!data.observed[day] || !known[source]) continue
                val isExposed = exposed(feature, day, cutoff[source]) ?: continue
                val cell = blockOfDay[day] * 3 + previous[day]
                totalN[cell]++
                if (bad[source]) totalY[cell]++
                if (isExposed) {
                    ownN[cell]++
                    if (bad[source]) ownY[cell]++
                }
            }
            result[feature] = pooled(cells, totalN, totalY, ownN, ownY)
        }
        return result
    }

    /** Cells with enough comparison days stand alone; the rest is pooled per previous-day state and level. */
    private fun pooled(cells: Int, totalN: IntArray, totalY: IntArray, ownN: IntArray, ownY: IntArray): Tally {
        val sum = StrataSum()
        fun groupOf(cell: Int) = blockLevel[cell / 3] * 3 + cell % 3
        val groups = ((blockLevel.maxOrNull() ?: 0) + 1) * 3
        val usedN = IntArray(groups)
        val usedY = IntArray(groups)
        val poolN = IntArray(groups)
        val poolY = IntArray(groups)
        for (cell in 0 until cells) {
            if (ownN[cell] == 0) continue
            val group = groupOf(cell)
            val m = totalN[cell] - ownN[cell]
            if (m >= TriggerEngine.MIN_COMPARISON) {
                sum.add(ownN[cell], ownY[cell], m, totalY[cell] - ownY[cell])
                usedN[group] += totalN[cell]
                usedY[group] += totalY[cell]
            } else {
                poolN[group] += ownN[cell]
                poolY[group] += ownY[cell]
            }
        }
        for (group in 0 until groups) {
            if (poolN[group] == 0) continue
            var groupN = 0
            var groupY = 0
            for (cell in 0 until cells) {
                if (groupOf(cell) != group) continue
                groupN += totalN[cell]
                groupY += totalY[cell]
            }
            val m = groupN - usedN[group] - poolN[group]
            if (m >= TriggerEngine.MIN_COMPARISON) sum.add(poolN[group], poolY[group], m, groupY - usedY[group] - poolY[group])
            else sum.notAssessable += poolN[group]
        }
        return sum.tally()
    }

    fun run(): DayReport {
        val real = evaluate(0)
        val shifts = ReactionShifter.shifts(observedDays.count)
        val maxima = DoubleArray(shifts.size + 1)
        maxima[0] = maxStatistic(real.values)
        var watchTotal = 0
        shifts.forEachIndexed { i, shift ->
            val tallies = evaluate(shift)
            maxima[i + 1] = maxStatistic(tallies.values)
            watchTotal += tallies.values.count { it.n >= TriggerEngine.MIN_N && it.observed >= 2 && it.z >= TriggerEngine.WATCH_Z }
        }
        val threshold = if (shifts.size >= ReactionShifter.MIN_SHIFTS && badDays > 0) {
            max(Stats.upperQuantile(maxima, 0.95), TriggerEngine.WATCH_Z)
        } else {
            null
        }
        val results = features.map { feature ->
            val tally = real.getValue(feature)
            DayResult(feature, tally, categorize(tally, threshold), feature.key in severe)
        }.sortedWith(
            compareBy<DayResult> { it.category.ordinal }
                .thenByDescending { it.ratioInterval?.first ?: -1.0 }
                .thenByDescending { it.tally.n },
        )
        return DayReport(this, results, threshold, shifts.size, if (shifts.isEmpty()) 0.0 else watchTotal.toDouble() / shifts.size)
    }

    private fun maxStatistic(tallies: Collection<Tally>): Double =
        tallies.filter { it.n >= TriggerEngine.MIN_N && it.observed >= TriggerEngine.MIN_OBSERVED }.maxOfOrNull { it.z } ?: 0.0

    private fun categorize(tally: Tally, threshold: Double?): Category = when {
        tally.n < TriggerEngine.MIN_N && tally.n + tally.notAssessable >= TriggerEngine.MIN_N -> Category.NOT_ASSESSABLE
        tally.n < TriggerEngine.MIN_N -> Category.TOO_LITTLE_DATA
        threshold != null && tally.z > threshold && tally.observed >= TriggerEngine.MIN_OBSERVED -> Category.SUSPICIOUS
        tally.observed >= 2 && tally.z >= TriggerEngine.WATCH_Z -> Category.WATCH
        else -> Category.NO_SIGNAL
    }

    companion object {
        const val FULL_DAY = 24 * Reactions.HOUR
        const val DEFAULT_CUTOFF = 14 * Reactions.HOUR
        const val MIN_REFERENCE_DAYS = 20
    }
}
