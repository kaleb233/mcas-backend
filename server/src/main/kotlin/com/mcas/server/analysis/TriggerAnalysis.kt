package com.mcas.server.analysis

import com.mcas.core.analysis.ReactionSource
import com.mcas.core.analysis.Reaction
import com.mcas.core.analysis.Reactions
import java.time.Instant
import kotlin.math.max
import kotlin.math.min
import com.mcas.core.Rules

/** Time after an exposure in which a reaction onset counts for it. */
enum class Window(val key: String, private val fromHours: Long, private val toHours: Long) {
    H0_2("0-2", 0, 2),
    H2_8("2-8", 2, 8),
    H0_8("0-8", 0, 8),
    H8_24("8-24", 8, 24),
    H0_24("0-24", 0, 24),
    H24_72("24-72", 24, 72),
    ;

    val fromMs: Long get() = fromHours * Reactions.HOUR
    val toMs: Long get() = toHours * Reactions.HOUR

    companion object {
        val PRIMARY = listOf(H0_8, H0_2, H2_8, H0_24, H24_72)
        val LATENCY = listOf(H0_2, H2_8, H8_24, H24_72)

        fun parse(key: String?): Window? = if (key == null) H0_8 else PRIMARY.firstOrNull { it.key == key }
    }
}

enum class CandidateKind { FOOD, FLAG, PREPARATION, TAG }

enum class Category { SUSPICIOUS, WATCH, NO_SIGNAL, NOT_ASSESSABLE, TOO_LITTLE_DATA }

enum class ExposureStatus { COUNTED, DURING_REACTION, UNOBSERVED, NO_COMPARISON }

class Candidate(
    val key: String,
    val kind: CandidateKind,
    val refId: String,
    /** Meal indices, or indices into [TriggerEngine.tagOccurrences] for tags. */
    val exposures: IntArray,
    /** Preparation candidates compare only meals whose preparation is known. */
    val knownPreparationOnly: Boolean = false,
) {
    val isTag: Boolean get() = kind == CandidateKind.TAG
}

/**
 * Observed vs. expected reactions after the assessable exposures of one candidate.
 * [expected] uses the rate of comparable exposures without the candidate (what is shown);
 * [z] is the stratified Cochran–Mantel–Haenszel statistic, which also accounts for the
 * uncertainty of the comparison rates (what decides).
 */
class Tally(
    val n: Int,
    val observed: Int,
    val expected: Double,
    val notAssessable: Int,
    private val expectedNull: Double = expected,
    private val variance: Double = expected,
) {
    val z: Double get() = if (variance > 1e-12) (observed - expectedNull) / kotlin.math.sqrt(variance) else 0.0
}

/** Sums strata of exposed (n, y) vs. comparison (m, u) into a [Tally]. */
class StrataSum {
    private var n = 0
    private var observed = 0
    private var expected = 0.0
    private var expectedNull = 0.0
    private var variance = 0.0
    var notAssessable = 0

    fun add(n: Int, y: Int, m: Int, u: Int) {
        this.n += n
        observed += y
        expected += n.toDouble() * u / m
        val total = n + m
        val reacted = y + u
        expectedNull += n.toDouble() * reacted / total
        if (total > 1) variance += n.toDouble() * m * reacted * (total - reacted) / (total.toDouble() * total * (total - 1))
    }

    fun tally() = Tally(n, observed, expected, notAssessable, expectedNull, variance)
}

class ExposureDetail(
    val index: Int,
    val time: Long,
    val day: Int,
    val status: ExposureStatus,
    /** Comparison rate for this exposure's stratum (expected reactions per exposure). */
    val expected: Double?,
    /** Index into the outcome onsets of the first reaction in the window, or -1. */
    val onset: Int,
    /** Within 24 h after an earlier reaction (compared only with exposures in the same phase). */
    val recent: Boolean,
)

data class CoExposure(val key: String, val count: Int, val share: Double)

class CandidateResult(
    val candidate: Candidate,
    val exposures: Int,
    val tally: Tally,
    val category: Category,
    val latency: List<Pair<Window, Tally>>,
    val sameMeal: List<CoExposure>,
    val before: List<CoExposure>,
    val without: Pair<String, Tally>?,
    val severe: Boolean,
    val masked: Int,
    val lastSeenDay: Int?,
    val medianLatencyMin: Int?,
) {
    val ratio: Double? get() = if (tally.expected > 0) tally.observed / tally.expected else null
    val ratioInterval: Pair<Double, Double>? get() =
        if (tally.expected > 0) Stats.poissonInterval(tally.observed).let { (lo, hi) -> lo / tally.expected to hi / tally.expected } else null

    /** Upper bound of the extra reaction risk per exposure that the data cannot rule out. */
    val excessRiskUpper: Double? get() =
        if (tally.n == 0) null else min(1.0, max(0.0, (Stats.poissonUpper(tally.observed) - tally.expected) / tally.n))
}

class TriggerReport(
    val engine: TriggerEngine,
    val results: List<CandidateResult>,
    /** z a candidate must beat to be "suspicious"; null when the range is too short for the test. */
    val threshold: Double?,
    val shifts: Int,
    /** Average number of candidates that reach "watch" when reactions are moved at random. */
    val chanceWatch: Double,
)

/**
 * Trigger candidates, per the method in docs/analysis.md: every meal (or timed tag) is compared
 * with meals without the candidate at the same time of day and in the same block, observed against
 * expected reactions in the window after it. Whether the excess beats chance is decided by moving
 * all reactions by whole days (family-wise over all candidates).
 */
class TriggerEngine(
    val data: AnalysisData,
    val window: Window,
    val sources: Set<ReactionSource>,
    val minSeverity: Int,
) {
    val reactions: List<Reaction> = data.reactions(sources, minSeverity)
    private val shifter = ReactionShifter(data, reactions)
    val realOutcomes: Outcomes = shifter.outcomes(0)
    private val untimedFrom = Array(data.days) { data.untimedFrom(it, sources) }
    val blocks: List<Block> = Blocks.compute(data)
    private val blockOfDay = Blocks.blockOfDay(blocks, data.days)
    private val blockCount = blocks.size

    /** How many days count in the stretch of a block: only blocks of the same level are pooled. */
    private val blockLevel = IntArray(blockCount) { data.stretches.level(blocks[it].start) }
    private val levels = (blockLevel.maxOrNull() ?: 0) + 1
    /** Cells: time-of-day slot × block × within 24 h after a reaction (no/yes). */
    private val cells = SLOTS * blockCount * 2

    val meals: List<MealObs> = data.meals
    private val mealTime = LongArray(meals.size) { meals[it].time }
    private val mealSlot = IntArray(meals.size) { slotOf(mealTime[it]) }
    private val mealBase = IntArray(meals.size) { (mealSlot[it] * blockCount + blockOfDay[meals[it].day]) * 2 }
    private val knownPreparation = BooleanArray(meals.size) { meals[it].preparation != null }

    val tagOccurrences: List<TagObs> = data.tagObs.filter { it.time != null }.sortedBy { it.time }
    private val tagTimes: Map<String, LongArray> =
        tagOccurrences.groupBy { it.tagId }.mapValues { (_, list) -> list.map { it.time!! }.toLongArray() }

    val candidates: List<Candidate> = buildCandidates()
    private val exposureTimes: Map<String, LongArray> = candidates.associate { candidate ->
        candidate.key to LongArray(candidate.exposures.size) { exposureTime(candidate, candidate.exposures[it]) }.also { it.sort() }
    }
    private val contexts = HashMap<Window, WindowContext>()

    fun exposureTime(candidate: Candidate, index: Int): Long =
        if (candidate.isTag) tagOccurrences[index].time!! else mealTime[index]

    fun exposureDay(candidate: Candidate, index: Int): Int =
        if (candidate.isTag) tagOccurrences[index].day else meals[index].day

    private fun slotOf(time: Long): Int {
        val hour = Instant.ofEpochMilli(time).atZone(data.zone).hour
        return SLOT_STARTS.indexOfLast { hour >= it }
    }

    private fun buildCandidates(): List<Candidate> {
        val list = mutableListOf<Candidate>()
        val byFood = LinkedHashMap<String, MutableList<Int>>()
        meals.forEachIndexed { i, meal -> meal.foods.forEach { byFood.getOrPut(it) { mutableListOf() } += i } }
        byFood.forEach { (foodId, indices) -> list += Candidate("food:$foodId", CandidateKind.FOOD, foodId, indices.toIntArray()) }

        fun flag(name: String, test: (FoodInfo) -> Boolean) {
            val indices = meals.indices.filter { i -> meals[i].foods.any { id -> data.foods[id]?.let(test) == true } }
            if (indices.isNotEmpty() && indices.size < meals.size) list += Candidate("flag:$name", CandidateKind.FLAG, name, indices.toIntArray())
        }
        flag(FLAG_HISTAMINE) { it.histamine }
        flag(FLAG_LIBERATOR) { it.liberator }
        flag(FLAG_DAO) { it.daoBlocker }

        PREPARATIONS.forEach { preparation ->
            val indices = meals.indices.filter { meals[it].preparation == preparation }
            if (indices.isNotEmpty()) {
                list += Candidate("prep:$preparation", CandidateKind.PREPARATION, preparation, indices.toIntArray(), knownPreparationOnly = true)
            }
        }
        tagOccurrences.indices.groupBy { tagOccurrences[it].tagId }.forEach { (tagId, indices) ->
            list += Candidate("tag:$tagId", CandidateKind.TAG, tagId, indices.toIntArray())
        }
        return list
    }

    private class CellCounts(cells: Int) {
        val n = IntArray(cells)
        val y = IntArray(cells)

        fun add(cell: Int, reacted: Boolean) {
            n[cell]++
            if (reacted) y[cell]++
        }
    }

    private class MealPass(
        val eligible: BooleanArray,
        val reacted: BooleanArray,
        val cell: IntArray,
        val all: CellCounts,
        val prepared: CellCounts,
    )

    /** Static (arrangement-independent) facts for one window. */
    inner class WindowContext(val window: Window) {
        val mealOk = BooleanArray(meals.size) { observable(mealTime[it]) }
        val tagOk = BooleanArray(tagOccurrences.size) { observable(tagOccurrences[it].time!!) }
        val sameBlock: Array<LongArray> = Array(tagOccurrences.size) { comparisonTimes(it, sameBlockOnly = true) }
        private val anyBlock = arrayOfNulls<LongArray>(tagOccurrences.size)

        fun anyBlock(index: Int): LongArray = anyBlock[index] ?: comparisonTimes(index, sameBlockOnly = false).also { anyBlock[index] = it }

        /** The exposure day and every day the window touches are observed and the window is over. */
        fun observable(time: Long): Boolean {
            val day = data.dayOf(time)
            if (!data.isObserved(day) || untimedFrom[day] != null) return false
            val end = time + window.toMs
            if (end > data.now) return false
            for (d in data.dayOf(time + window.fromMs)..data.dayOf(end)) {
                // A window that is over before a bad day begins says nothing about that day, nor the day about it.
                if (!data.isObserved(d) || untimedFrom[d]?.let { end > it } == true) return false
            }
            return true
        }

        /** Same clock time (±1 h) on other observed days without the tag in the preceding window. */
        private fun comparisonTimes(index: Int, sameBlockOnly: Boolean): LongArray {
            val occurrence = tagOccurrences[index]
            val offset = occurrence.time!! - data.dayStart[occurrence.day]
            val ownTimes = tagTimes.getValue(occurrence.tagId)
            val result = ArrayList<Long>()
            for (day in 0 until data.days) {
                if (day == occurrence.day || !data.isObserved(day) || data.stretches.level(day) != data.stretches.level(occurrence.day)) continue
                if (sameBlockOnly && blockOfDay[day] != blockOfDay[occurrence.day]) continue
                for (jitter in COMPARISON_JITTER) {
                    val time = data.dayStart[day] + offset + jitter
                    if (observable(time) && !hasTimeIn(ownTimes, time - window.toMs, time)) result += time
                }
            }
            return result.toLongArray()
        }
    }

    fun context(window: Window): WindowContext = contexts.getOrPut(window) { WindowContext(window) }

    private fun mealPass(ctx: WindowContext, out: Outcomes, population: BooleanArray?): MealPass {
        val eligible = BooleanArray(meals.size)
        val reacted = BooleanArray(meals.size)
        val cell = IntArray(meals.size)
        val all = CellCounts(cells)
        val prepared = CellCounts(cells)
        for (i in meals.indices) {
            val time = mealTime[i]
            if (!ctx.mealOk[i] || out.active(time) || (population != null && !population[i])) continue
            eligible[i] = true
            reacted[i] = out.any(time + ctx.window.fromMs, time + ctx.window.toMs)
            cell[i] = mealBase[i] + if (out.recent(time)) 1 else 0
            all.add(cell[i], reacted[i])
            if (knownPreparation[i]) prepared.add(cell[i], reacted[i])
        }
        return MealPass(eligible, reacted, cell, all, prepared)
    }

    /**
     * Each cell with enough comparison meals is a stratum of its own; the candidate's remaining
     * cells are pooled per slot and phase across the blocks of the same level (with the comparison meals
     * of all cells that are not already used). [rates] receives the comparison rate per cell.
     */
    private fun mealTally(candidate: Candidate, pass: MealPass, rates: MutableMap<Int, Double>? = null): Tally {
        val totals = if (candidate.knownPreparationOnly) pass.prepared else pass.all
        val own = CellCounts(cells)
        for (i in candidate.exposures) if (pass.eligible[i]) own.add(pass.cell[i], pass.reacted[i])
        val sum = StrataSum()
        val groups = SLOTS * levels * 2
        val usedN = IntArray(groups)
        val usedY = IntArray(groups)
        val poolN = IntArray(groups)
        val poolY = IntArray(groups)
        val poolCells = Array(groups) { mutableListOf<Int>() }
        for (cell in 0 until cells) {
            if (own.n[cell] == 0) continue
            val group = groupOf(cell)
            val m = totals.n[cell] - own.n[cell]
            if (m >= MIN_COMPARISON) {
                val u = totals.y[cell] - own.y[cell]
                sum.add(own.n[cell], own.y[cell], m, u)
                usedN[group] += totals.n[cell]
                usedY[group] += totals.y[cell]
                rates?.put(cell, u.toDouble() / m)
            } else {
                poolN[group] += own.n[cell]
                poolY[group] += own.y[cell]
                poolCells[group] += cell
            }
        }
        for (group in 0 until groups) {
            if (poolN[group] == 0) continue
            var groupN = 0
            var groupY = 0
            for (block in 0 until blockCount) {
                if (blockLevel[block] != group / 2 % levels) continue
                val cell = ((group / 2 / levels) * blockCount + block) * 2 + group % 2
                groupN += totals.n[cell]
                groupY += totals.y[cell]
            }
            val m = groupN - usedN[group] - poolN[group]
            val u = groupY - usedY[group] - poolY[group]
            if (m >= MIN_COMPARISON) {
                sum.add(poolN[group], poolY[group], m, u)
                poolCells[group].forEach { rates?.put(it, u.toDouble() / m) }
            } else {
                sum.notAssessable += poolN[group]
            }
        }
        return sum.tally()
    }

    private fun groupOf(cell: Int) = ((cell / 2 / blockCount) * levels + blockLevel[cell / 2 % blockCount]) * 2 + cell % 2

    /** (count, reacted) of usable comparison times in the same phase, or null when too few. */
    private fun tagComparison(ctx: WindowContext, out: Outcomes, times: LongArray, recent: Boolean): IntArray? {
        var count = 0
        var reacted = 0
        for (time in times) {
            if (out.active(time) || out.recent(time) != recent) continue
            count++
            if (out.any(time + ctx.window.fromMs, time + ctx.window.toMs)) reacted++
        }
        return if (count >= MIN_COMPARISON) intArrayOf(count, reacted) else null
    }

    /** Each tag occurrence is matched with its comparison times (a stratum of its own). */
    private fun tagTally(candidate: Candidate, ctx: WindowContext, out: Outcomes, rates: MutableMap<Int, Double>? = null): Tally {
        val sum = StrataSum()
        for (index in candidate.exposures) {
            val time = tagOccurrences[index].time!!
            if (!ctx.tagOk[index] || out.active(time)) continue
            val recent = out.recent(time)
            val comparison = tagComparison(ctx, out, ctx.sameBlock[index], recent)
                ?: tagComparison(ctx, out, ctx.anyBlock(index), recent)
            if (comparison == null) {
                sum.notAssessable++
                continue
            }
            val reacted = if (out.any(time + ctx.window.fromMs, time + ctx.window.toMs)) 1 else 0
            sum.add(1, reacted, comparison[0], comparison[1])
            rates?.put(index, comparison[1].toDouble() / comparison[0])
        }
        return sum.tally()
    }

    fun evaluate(
        ctx: WindowContext,
        out: Outcomes,
        only: Collection<Candidate> = candidates,
        population: BooleanArray? = null,
    ): Map<Candidate, Tally> {
        val result = HashMap<Candidate, Tally>(only.size * 2)
        val pass = if (only.any { !it.isTag }) mealPass(ctx, out, population) else null
        for (candidate in only) {
            result[candidate] = if (candidate.isTag) tagTally(candidate, ctx, out) else mealTally(candidate, pass!!)
        }
        return result
    }

    /** Every exposure of [candidate] with what happened in its window (for drilldowns). */
    fun details(candidate: Candidate, window: Window = this.window, out: Outcomes = realOutcomes): List<ExposureDetail> {
        val ctx = context(window)
        val rates = HashMap<Int, Double>()
        if (candidate.isTag) {
            tagTally(candidate, ctx, out, rates)
            return candidate.exposures.map { index ->
                val time = tagOccurrences[index].time!!
                val status = when {
                    !ctx.tagOk[index] -> ExposureStatus.UNOBSERVED
                    out.active(time) -> ExposureStatus.DURING_REACTION
                    index !in rates -> ExposureStatus.NO_COMPARISON
                    else -> ExposureStatus.COUNTED
                }
                ExposureDetail(
                    index, time, tagOccurrences[index].day, status, rates[index],
                    out.first(time + window.fromMs, time + window.toMs), out.recent(time),
                )
            }
        }
        val pass = mealPass(ctx, out, null)
        mealTally(candidate, pass, rates)
        return candidate.exposures.map { index ->
            val time = mealTime[index]
            val rate = if (pass.eligible[index]) rates[pass.cell[index]] else null
            val status = when {
                !ctx.mealOk[index] -> ExposureStatus.UNOBSERVED
                out.active(time) -> ExposureStatus.DURING_REACTION
                rate == null -> ExposureStatus.NO_COMPARISON
                else -> ExposureStatus.COUNTED
            }
            ExposureDetail(index, time, meals[index].day, status, rate, out.first(time + window.fromMs, time + window.toMs), out.recent(time))
        }
    }

    fun run(): TriggerReport {
        val ctx = context(window)
        val real = evaluate(ctx, realOutcomes)
        val shifts = ReactionShifter.shifts(shifter.span)
        val maxima = DoubleArray(shifts.size + 1)
        maxima[0] = maxStatistic(real.values)
        var watchTotal = 0
        shifts.forEachIndexed { i, shift ->
            val tallies = evaluate(ctx, shifter.outcomes(shift))
            maxima[i + 1] = maxStatistic(tallies.values)
            watchTotal += tallies.values.count(::reachesWatch)
        }
        val threshold = if (shifts.size >= ReactionShifter.MIN_SHIFTS && reactions.isNotEmpty()) {
            max(Stats.upperQuantile(maxima, 0.95), WATCH_Z)
        } else {
            null
        }

        val latency = Window.LATENCY.associateWith { evaluate(context(it), realOutcomes) }
        val categories = candidates.associateWith { categorize(real.getValue(it), threshold) }
        val signal = candidates.filter { categories[it] == Category.SUSPICIOUS || categories[it] == Category.WATCH }
        val safetyReactions = data.reactions(ReactionSource.entries.toSet(), 1)
        val safety = Outcomes.of(LongArray(safetyReactions.size) { safetyReactions[it].start }, LongArray(safetyReactions.size))
        val rescueTimes = data.meds.filter { data.medications[it.medicationId]?.asNeeded == true }.map { it.time }.sorted().toLongArray()

        val details = signal.associateWith { details(it) }
        val before = signal.associateWith { candidate -> coExposureBefore(candidate, details.getValue(candidate), signal) }
        val results = candidates.map { candidate ->
            val tally = real.getValue(candidate)
            val category = categories.getValue(candidate)
            val candidateDetails = details[candidate]
            CandidateResult(
                candidate = candidate,
                exposures = candidate.exposures.size,
                tally = tally,
                category = category,
                latency = Window.LATENCY.map { it to latency.getValue(it).getValue(candidate) },
                sameMeal = if (candidate.kind == CandidateKind.FOOD && candidate in details) sameMeal(candidate) else emptyList(),
                before = before[candidate].orEmpty(),
                without = if (candidate in details) without(candidate, ctx, real, categories, before[candidate].orEmpty()) else null,
                severe = severe(candidate, safety, safetyReactions),
                masked = exposureTimes.getValue(candidate.key).count { hasTimeIn(rescueTimes, it - RESCUE_MS, it + RESCUE_MS) },
                lastSeenDay = candidate.exposures.maxOfOrNull { exposureDay(candidate, it) },
                medianLatencyMin = candidateDetails
                    ?.filter { it.status == ExposureStatus.COUNTED && it.onset >= 0 }
                    ?.map { (realOutcomes.onsets[it.onset] - it.time) / 60_000.0 }
                    ?.let { Stats.median(it) }
                    ?.toInt(),
            )
        }.sortedWith(
            compareBy<CandidateResult> { it.category.ordinal }
                .thenByDescending { it.ratioInterval?.first ?: -1.0 }
                .thenByDescending { it.tally.n },
        )
        return TriggerReport(this, results, threshold, shifts.size, if (shifts.isEmpty()) 0.0 else watchTotal.toDouble() / shifts.size)
    }

    private fun maxStatistic(tallies: Collection<Tally>): Double =
        tallies.filter { it.n >= MIN_N && it.observed >= MIN_OBSERVED }.maxOfOrNull { it.z } ?: 0.0

    private fun reachesWatch(tally: Tally) = tally.n >= MIN_N && tally.observed >= 2 && tally.z >= WATCH_Z

    fun categorize(tally: Tally, threshold: Double?): Category = when {
        tally.n < MIN_N && tally.n + tally.notAssessable >= MIN_N -> Category.NOT_ASSESSABLE
        tally.n < MIN_N -> Category.TOO_LITTLE_DATA
        threshold != null && tally.z > threshold && tally.observed >= MIN_OBSERVED -> Category.SUSPICIOUS
        reachesWatch(tally) -> Category.WATCH
        else -> Category.NO_SIGNAL
    }

    /** Other foods that are part of most meals with [candidate]. */
    private fun sameMeal(candidate: Candidate): List<CoExposure> {
        val counts = HashMap<String, Int>()
        for (index in candidate.exposures) meals[index].foods.forEach { if (it != candidate.refId) counts.merge(it, 1, Int::plus) }
        val total = candidate.exposures.size
        return counts.filter { (_, count) -> count >= 3 && count.toDouble() / total >= CO_SHARE }
            .map { (food, count) -> CoExposure("food:$food", count, Stats.round(count.toDouble() / total, 3)) }
            .sortedByDescending { it.share }
            .take(3)
    }

    /** Of the reactions counted for [candidate], how many also had another signal candidate shortly before. */
    private fun coExposureBefore(candidate: Candidate, details: List<ExposureDetail>, signal: List<Candidate>): List<CoExposure> {
        val onsets = details.filter { it.status == ExposureStatus.COUNTED && it.onset >= 0 }.map { realOutcomes.onsets[it.onset] }.distinct()
        if (onsets.isEmpty()) return emptyList()
        return signal.filter { it !== candidate && (it.kind == CandidateKind.FOOD || it.kind == CandidateKind.TAG) }
            .mapNotNull { other ->
                val times = exposureTimes.getValue(other.key)
                val count = onsets.count { onset -> hasTimeIn(times, onset - window.toMs, onset) }
                val share = count.toDouble() / onsets.size
                if (count >= 2 && share >= CO_SHARE) CoExposure(other.key, count, Stats.round(share, 3)) else null
            }
            .sortedByDescending { it.share }
            .take(3)
    }

    /**
     * The candidate again, leaving out every meal (exposed or comparison) whose window contains the
     * strongest other suspect: for a flag the strongest single food with that flag, otherwise a
     * suspicious candidate that preceded most of its reactions.
     */
    private fun without(
        candidate: Candidate,
        ctx: WindowContext,
        real: Map<Candidate, Tally>,
        categories: Map<Candidate, Category>,
        before: List<CoExposure>,
    ): Pair<String, Tally>? {
        if (candidate.isTag) return null
        val signalFoods = candidates.filter {
            it.kind == CandidateKind.FOOD && it !== candidate &&
                (categories[it] == Category.SUSPICIOUS || categories[it] == Category.WATCH)
        }
        val other = when (candidate.kind) {
            CandidateKind.FLAG -> signalFoods.filter { food -> data.foods[food.refId]?.let { flagTest(candidate.refId, it) } == true }
            else -> {
                val keys = before.map { it.key }.toSet()
                signalFoods.filter { it.key in keys && categories[it] == Category.SUSPICIOUS }
            }
        }.maxByOrNull { real.getValue(it).z } ?: return null
        val times = exposureTimes.getValue(other.key)
        val population = BooleanArray(meals.size) { !hasTimeIn(times, mealTime[it], mealTime[it] + window.toMs) }
        return other.key to evaluate(ctx, realOutcomes, listOf(candidate), population).getValue(candidate)
    }

    /** Any reaction of grade ≥ 3 or with airway/circulation symptoms in a window after the candidate. */
    private fun severe(candidate: Candidate, safety: Outcomes, safetyReactions: List<Reaction>): Boolean =
        exposureTimes.getValue(candidate.key).any { time ->
            var index = safety.first(time + window.fromMs, time + window.toMs)
            while (index >= 0 && index < safety.onsets.size && safety.onsets[index] <= time + window.toMs) {
                val reaction = safetyReactions[safety.reactionIndex[index]]
                if (Rules.discussWithDoctor(reaction.grade, reaction.organSystems)) return@any true
                index++
            }
            false
        }

    companion object {
        const val SLOTS = 4
        private val SLOT_STARTS = intArrayOf(0, 10, 14, 17)
        const val MIN_COMPARISON = 10
        const val MIN_N = 5
        const val MIN_OBSERVED = 3
        const val WATCH_Z = 2.0
        const val CO_SHARE = 0.5
        const val RESCUE_MS = 2 * Reactions.HOUR
        private val COMPARISON_JITTER = longArrayOf(-Reactions.HOUR, 0, Reactions.HOUR)
        val CRITICAL_ORGANS = com.mcas.core.Rules.CRITICAL_ORGANS
        val PREPARATIONS = listOf("LEFTOVER", "PROCESSED", "EATING_OUT")
        const val FLAG_HISTAMINE = "histamine"
        const val FLAG_LIBERATOR = "liberator"
        const val FLAG_DAO = "dao"

        fun flagTest(flag: String, food: FoodInfo): Boolean = when (flag) {
            FLAG_HISTAMINE -> food.histamine
            FLAG_LIBERATOR -> food.liberator
            FLAG_DAO -> food.daoBlocker
            else -> false
        }

        /** Whether any of the sorted [times] lies in [from, to]. */
        fun hasTimeIn(times: LongArray, from: Long, to: Long): Boolean {
            var lo = 0
            var hi = times.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (times[mid] < from) lo = mid + 1 else hi = mid
            }
            return lo < times.size && times[lo] <= to
        }
    }
}
