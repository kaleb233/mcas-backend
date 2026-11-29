package com.mcas.server.analysis

/** A stretch of regular intake, estimated from the days with an intake (indices of one calendar). */
data class Regimen(val first: Int, val last: Int, val intakeDays: Int)

/**
 * Estimates regular regimens from intake days: gaps of at most [MAX_GAP] days, at least [MIN_DAYS]
 * intake days. Used where no therapy phase is recorded and to suggest phases from the history.
 */
object Regimens {
    const val MIN_DAYS = 14
    const val MAX_GAP = 7

    /** [days] must be sorted and distinct. */
    fun segments(days: List<Int>): List<Regimen> {
        if (days.isEmpty()) return emptyList()
        val out = mutableListOf<Regimen>()
        var start = days.first()
        var previous = days.first()
        var count = 0
        for (day in days) {
            if (day - previous > MAX_GAP) {
                if (count >= MIN_DAYS) out += Regimen(start, previous, count)
                start = day
                count = 0
            }
            count++
            previous = day
        }
        if (count >= MIN_DAYS) out += Regimen(start, previous, count)
        return out
    }
}
