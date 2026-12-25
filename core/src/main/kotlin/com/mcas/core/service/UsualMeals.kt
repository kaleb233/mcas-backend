package com.mcas.core.service

import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * Which usual meals of the person are in the journal of a day (ADR 0024). A usual meal has an entry when one was made
 * from it (its id says so), or when another meal around its time stands for it: then the person ate something else, and
 * nothing is to be entered on top of that.
 */
object UsualMeals {
    /** A usual meal or an entry, [at] a moment (epoch ms). */
    data class Item(val id: String, val at: Long, val snack: Boolean)

    /** What a day has for a usual meal: the [entry] that stands for it, or nothing because the person took it out of the day. */
    class Found(val entry: String?, val removed: Boolean)

    /** The usual meals of the person by time of day. */
    fun live(conn: Sql, store: RowStore): List<Stored> = store.list(conn, Tables.usualMeals, "deleted = 0", orderBy = "time, name COLLATE NOCASE, id")

    /** Every usual meal by time of day, with its entry on [date]. */
    fun ofDay(conn: Sql, store: RowStore, date: LocalDate, zone: ZoneId): List<DayUsualMealDto> {
        val usual = live(conn, store)
        val found = find(conn, store, usual, date, zone)
        return usual.map { meal -> found.getValue(meal.id).let { DayUsualMealDto(meal.toUsualMealDto(), it.entry, it.removed) } }
    }

    /** What [date] has for each of the [usual] meals, by their id. */
    fun find(conn: Sql, store: RowStore, usual: List<Stored>, date: LocalDate, zone: ZoneId): Map<String, Found> {
        if (usual.isEmpty()) return emptyMap()
        val day = date.toString()
        val made = usual.mapNotNull { meal -> store.get(conn, Tables.mealEntries, Ids.usualMealEntryId(meal.id, day))?.let { meal.id to it } }.toMap()
        val entries = made.filterValues { isOn(it, day) }.mapValues { it.value.id }
        val others = store.list(conn, Tables.mealEntries, "deleted = 0 AND date = ?", listOf(day)).filter { it.id !in entries.values }
        val around = around(
            usual.filter { it.id !in entries }.map { Item(it.id, moment(it, date, zone), it.data["size"] == SNACK) },
            others.map { Item(it.id, (it.data["timestamp"] as Number).toLong(), it.data["size"] == SNACK) },
        )
        return usual.associate { meal ->
            val entry = entries[meal.id] ?: around[meal.id]
            meal.id to Found(entry, removed = entry == null && meal.id in made)
        }
    }

    /** Whether the meal [entry] is (still) part of [day]: not deleted, and not moved to another one. */
    fun isOn(entry: Stored, day: String): Boolean = !entry.deleted && entry.data["date"] == day

    /** When [meal] is usually eaten on [date]. */
    fun moment(meal: Stored, date: LocalDate, zone: ZoneId): Long =
        date.atTime(LocalTime.parse(meal.data["time"] as String)).atZone(zone).toInstant().toEpochMilli()

    /**
     * The entry that stands for each of the [usual] meals, the closest in time first and each only once. A snack stands
     * for a snack only: an apple at nine is no breakfast.
     */
    fun around(usual: List<Item>, entries: List<Item>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val pairs = usual.flatMap { meal -> entries.filter { abs(it.at - meal.at) <= Rules.USUAL_MEAL_WINDOW_MS && (meal.snack || !it.snack) }.map { meal to it } }
        for ((meal, entry) in pairs.sortedWith(compareBy({ abs(it.second.at - it.first.at) }, { it.first.at }, { it.second.at }))) {
            if (meal.id !in out && entry.id !in out.values) out[meal.id] = entry.id
        }
        return out
    }

    private const val SNACK = "SNACK"
}
