package com.mcas.server.analysis

import kotlin.math.max
import kotlin.math.roundToInt

/** A stretch of days whose baseline reaction rate is assumed comparable. */
data class Block(val start: Int, val end: Int, val reason: String, val refId: String? = null)

/**
 * Splits the range into roughly four-week blocks. A block also ends where the situation changes:
 * a regularly taken medication starts or stops, or symptoms start being logged as entries instead
 * of tags (the outcome is measured differently from then on).
 */
object Blocks {
    const val TARGET_DAYS = 28
    const val MIN_DISTANCE = 7
    private const val REGIMEN_MIN_DAYS = 14
    private const val REGIMEN_MAX_GAP = 7

    fun compute(data: AnalysisData): List<Block> {
        val changes = mutableListOf<Block>()
        data.meds.groupBy { it.medicationId }.forEach { (medicationId, intakes) ->
            if (data.medications[medicationId]?.asNeeded != false) return@forEach
            val days = intakes.map { it.day }.distinct().sorted()
            var segmentStart = days.first()
            var previous = days.first()
            var count = 0
            fun close(last: Int) {
                if (count < REGIMEN_MIN_DAYS) return
                if (segmentStart >= MIN_DISTANCE) changes += Block(segmentStart, segmentStart, "MEDICATION_START", medicationId)
                if (last + 1 <= data.days - MIN_DISTANCE) changes += Block(last + 1, last + 1, "MEDICATION_STOP", medicationId)
            }
            for (day in days) {
                if (day - previous > REGIMEN_MAX_GAP) {
                    close(previous)
                    segmentStart = day
                    count = 0
                }
                count++
                previous = day
            }
            close(previous)
        }
        data.firstSymptomEntryDay?.let { day ->
            if (day >= MIN_DISTANCE && day <= data.days - MIN_DISTANCE) changes += Block(day, day, "SYMPTOM_ENTRIES")
        }

        val cuts = mutableListOf<Block>()
        for (change in changes.sortedBy { it.start }) {
            if (change.start - (cuts.lastOrNull()?.start ?: 0) >= MIN_DISTANCE) cuts += change
        }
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

    fun blockOfDay(blocks: List<Block>, days: Int): IntArray {
        val result = IntArray(days)
        blocks.forEachIndexed { index, block -> for (day in block.start until block.end) result[day] = index }
        return result
    }
}
