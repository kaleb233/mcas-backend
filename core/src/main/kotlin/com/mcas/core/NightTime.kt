package com.mcas.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Times of a night belong to the evening's date (night entries, sleep start): a time from 00:00 to 11:59 lies on the
 * next calendar day. The web app does the same in `web/src/lib/dates.ts` (`nightTimestamp`).
 */
object NightTime {
    /** From this hour on a time still belongs to the evening's own date. */
    const val NEXT_DAY_BEFORE_HOUR = 12

    fun isNextDay(time: LocalTime): Boolean = time.hour < NEXT_DAY_BEFORE_HOUR

    /** Epoch ms of [time] in the night that begins on the evening of [date], in [zone]. */
    fun timestamp(date: LocalDate, time: LocalTime, zone: ZoneId): Long {
        val day = if (isNextDay(time)) date.plusDays(1) else date
        return day.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }
}
