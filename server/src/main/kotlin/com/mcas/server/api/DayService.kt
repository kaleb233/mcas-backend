package com.mcas.server.api

import com.mcas.server.db.Database
import com.mcas.server.db.RowStore
import com.mcas.server.db.Tables
import com.mcas.server.db.query
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class DayService(private val db: Database, private val store: RowStore) {

    fun detail(date: String): DayDetailDto = db.read { conn ->
        fun where() = "deleted = 0 AND date = ?"
        DayDetailDto(
            date = date,
            dailyLog = store.dailyLogByDate(conn, date)?.takeUnless { it.deleted }?.toDailyLogDto(),
            drinks = store.list(conn, Tables.drinkEntries, where(), listOf(date), "timestamp").map { it.toDrinkDto() },
            meals = store.list(conn, Tables.mealEntries, where(), listOf(date), "timestamp").map { it.toMealDto() },
            medications = store.list(conn, Tables.medicationEntries, where(), listOf(date), "timestamp").map { it.toMedicationEntryDto() },
            dayTags = store.list(conn, Tables.dayTags, where(), listOf(date), "COALESCE(timestamp, 0)").map { it.toDayTagDto() },
            nightEntries = store.list(conn, Tables.nightEntries, where(), listOf(date), "wakeTime").map { it.toNightEntryDto() },
        )
    }

    /** One summary per date that has any data, ascending. */
    fun summaries(from: String, to: String): List<DaySummaryDto> {
        val start = LocalDate.parse(from)
        val end = LocalDate.parse(to)
        if (end.isBefore(start)) badRequest("validation", "to must not be before from")
        if (ChronoUnit.DAYS.between(start, end) > 3700) badRequest("validation", "range too large")

        return db.read { conn ->
            val logs = store.list(conn, Tables.dailyLogs, "deleted = 0 AND date BETWEEN ? AND ?", listOf(from, to))
                .associateBy({ it.data["date"] as String }, { it.toDailyLogDto() })

            val fluidDay = HashMap<String, Int>()
            val fluidNight = HashMap<String, Int>()
            conn.query(
                "SELECT date, isNight, SUM(volumeMl) FROM drink_entries WHERE deleted = 0 AND date BETWEEN ? AND ? GROUP BY date, isNight",
                from, to,
            ) { rs ->
                val target = if (rs.getInt(2) != 0) fluidNight else fluidDay
                target.merge(rs.getString(1), rs.getInt(3), Int::plus)
            }
            val nightWakes = HashMap<String, Int>()
            conn.query(
                "SELECT date, COUNT(*), COALESCE(SUM(drinkVolumeMl), 0) FROM night_entries WHERE deleted = 0 AND date BETWEEN ? AND ? GROUP BY date",
                from, to,
            ) { rs ->
                nightWakes[rs.getString(1)] = rs.getInt(2)
                fluidNight.merge(rs.getString(1), rs.getInt(3), Int::plus)
            }
            val mealCount = HashMap<String, Int>()
            conn.query(
                "SELECT date, COUNT(*) FROM meal_entries WHERE deleted = 0 AND date BETWEEN ? AND ? GROUP BY date",
                from, to,
            ) { rs -> mealCount[rs.getString(1)] = rs.getInt(2) }
            val foods = HashMap<String, LinkedHashSet<String>>()
            conn.query(
                """
                SELECT m.date, x.foodItemId FROM meal_entries m
                JOIN ${Tables.MEAL_FOODS} x ON x.mealEntryId = m.id
                WHERE m.deleted = 0 AND m.date BETWEEN ? AND ?
                ORDER BY m.timestamp
                """.trimIndent(),
                from, to,
            ) { rs -> foods.getOrPut(rs.getString(1)) { LinkedHashSet() }.add(rs.getString(2)) }
            val meds = HashMap<String, MutableList<DayMedicationDto>>()
            conn.query(
                "SELECT date, medicationDefId, dose FROM medication_entries WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY timestamp",
                from, to,
            ) { rs ->
                val dose = rs.getDouble(3).takeUnless { rs.wasNull() }
                meds.getOrPut(rs.getString(1)) { mutableListOf() }.add(DayMedicationDto(rs.getString(2), dose))
            }
            val tags = HashMap<String, LinkedHashSet<String>>()
            conn.query(
                "SELECT date, tagId FROM day_tags WHERE deleted = 0 AND date BETWEEN ? AND ? ORDER BY COALESCE(timestamp, 0)",
                from, to,
            ) { rs -> tags.getOrPut(rs.getString(1)) { LinkedHashSet() }.add(rs.getString(2)) }

            val dates = sortedSetOf<String>().apply {
                addAll(logs.keys); addAll(fluidDay.keys); addAll(fluidNight.keys); addAll(mealCount.keys)
                addAll(meds.keys); addAll(tags.keys); addAll(nightWakes.keys)
            }
            dates.map { date ->
                DaySummaryDto(
                    date = date,
                    dailyLog = logs[date],
                    fluidDayMl = fluidDay[date] ?: 0,
                    fluidNightMl = fluidNight[date] ?: 0,
                    mealCount = mealCount[date] ?: 0,
                    foodIds = foods[date]?.toList().orEmpty(),
                    medications = meds[date].orEmpty(),
                    tagIds = tags[date]?.toList().orEmpty(),
                    nightWakeCount = nightWakes[date] ?: 0,
                )
            }
        }
    }
}
