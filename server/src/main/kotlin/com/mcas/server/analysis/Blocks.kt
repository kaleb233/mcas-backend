package com.mcas.server.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A stretch of days whose baseline reaction rate is assumed comparable. */
data class Block(val start: Int, val end: Int, val reason: String, val refId: String? = null)

/**
 * Splits the range into roughly four-week blocks. A block also ends where the situation changes:
 * a regular medication starts, stops or changes its dose (recorded therapy phases, otherwise regimens
 * estimated from the intakes), a ramp-up ends, or symptoms start being logged as entries instead of
 * tags (the outcome is measured differently from then on). None of this depends on reactions, so the
 * day-shift test stays valid for any block layout.
 */
object Blocks {
    const val TARGET_DAYS = 28
    const val MIN_DISTANCE = 7

    fun compute(data: AnalysisData): List<Block> {
        val inRange = TherapyChanges.compute(data).filter { it.day in MIN_DISTANCE..data.days - MIN_DISTANCE }
        val changes = inRange.filter { it.kind != ChangeKind.RAMPED }
            .map { Block(it.day, it.day, reason(it.kind), it.medicationId) }
            .toMutableList()
        data.firstSymptomEntryDay?.let { day ->
            if (day >= MIN_DISTANCE && day <= data.days - MIN_DISTANCE) changes += Block(day, day, "SYMPTOM_ENTRIES")
        }

        val cuts = mutableListOf<Block>()
        for (change in changes.sortedBy { it.start }) {
            if (change.start - (cuts.lastOrNull()?.start ?: 0) >= MIN_DISTANCE) cuts += change
        }
        // The end of a ramp-up is the weakest reason for a new block: only where no other cut is near.
        for (ramp in inRange.filter { it.kind == ChangeKind.RAMPED }.sortedBy { it.day }) {
            if (cuts.none { abs(it.start - ramp.day) < MIN_DISTANCE }) {
                cuts += Block(ramp.day, ramp.day, "MEDICATION_RAMPED", ramp.medicationId)
            }
        }
        cuts.sortBy { it.start }
        val bounds = listOf(Block(0, 0, "START")) + cuts + listOf(Block(data.days, data.days, "END"))
        val blocks = mutableListOf<Block>()
        for (i in 0 until bounds.size - 1) {
            val start = bounds[i].start
            val length = bounds[i + 1].start - start
            if (length <= 0) continue
            val parts = max(1, (length / TARGET_DAYS.toDouble()).roundToInt())
            for (part in 0 until parts) {
                val from = start + length * part / parts
                val to = start + length * (part + 1) / parts
                blocks += if (part == 0) Block(from, to, bounds[i].reason, bounds[i].refId) else Block(from, to, "SPLIT")
            }
        }
        return blocks
    }

    private fun reason(kind: ChangeKind) = when (kind) {
        ChangeKind.START -> "MEDICATION_START"
        ChangeKind.STOP -> "MEDICATION_STOP"
        ChangeKind.DOSE_CHANGE -> "MEDICATION_CHANGE"
        ChangeKind.RAMPED -> "MEDICATION_RAMPED"
    }

    fun blockOfDay(blocks: List<Block>, days: Int): IntArray {
        val result = IntArray(days)
        blocks.forEachIndexed { index, block -> for (day in block.start until block.end) result[day] = index }
        return result
    }
}
