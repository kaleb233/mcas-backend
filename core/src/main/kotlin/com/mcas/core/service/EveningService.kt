package com.mcas.core.service

import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.EveningDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.MealDto
import com.mcas.core.api.Protocol
import com.mcas.core.api.SeenUsualMealInput
import com.mcas.core.api.UsualMealDto
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.api.UsualMealInput
import com.mcas.core.api.badRequest
import com.mcas.core.api.conflict
import com.mcas.core.api.notFound
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.queryOne
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

/**
 * The evening answer and the usual meals (ADR 0024). "Everything as usual" is something the person says about a day, so
 * it is stored as such, and the usual meals it names become ordinary entries. Their id follows from usual meal and day:
 * the same answer from phone and web, or once more after a lost reply, is still one entry.
 */
class EveningService(private val db: SqlDatabase, private val store: RowStore, private val entries: EntryService, private val zone: ZoneId) {

    fun createUsualMeal(input: UsualMealInput): UsualMealDto =
        entries.create(Tables.usualMeals, values(input), id = input.id, createdAt = input.createdAt) { it.toUsualMealDto() }

    fun updateUsualMeal(id: String, input: UsualMealInput): UsualMealDto =
        entries.update(Tables.usualMeals, id, input.baseRev, values(input)) { it.toUsualMealDto() }

    /** Saves how the day was and enters the usual meals that have no entry yet, all of it or nothing. */
    fun answer(dateRaw: String, input: EveningInput): EveningDto {
        val date = Validation.date(dateRaw)
        val ratings = mapOf(
            Protocol.DailyLogFields.THIRST to rating(input.thirst, "thirst"),
            Protocol.DailyLogFields.NIGHT_RATING to rating(input.nightRating, "nightRating"),
            Protocol.DailyLogFields.COMPLAINTS to rating(input.complaints, "complaints"),
        )
        if (input.usualMeals.size > Rules.MAX_USUAL_MEALS) badRequest(ErrorCodes.VALIDATION, "too many usual meals")
        return db.write { conn ->
            val log = entries.setDailyLog(conn, date, ratings, input.baseRev, together = true)
            val named = input.usualMeals.distinctBy { it.id }.map { seen(conn, it) }
            val found = UsualMeals.find(conn, store, UsualMeals.live(conn, store).filter { usual -> named.none { it.id == usual.id } } + named, LocalDate.parse(date), zone)
            val meals = named.mapNotNull { usual ->
                val there = found.getValue(usual.id)
                when {
                    there.entry != null -> store.get(conn, Tables.mealEntries, there.entry)
                    there.removed || isGone(conn, usual) -> null
                    else -> enter(conn, usual, date, null, null)
                }
            }
            EveningDto(log.toDailyLogDto(), meals.map { it.toMealDto() })
        }
    }

    /**
     * A usual meal as it was when the person said that they had it. An answer can take days to get here, and what changed
     * meanwhile, or that the usual meal was deleted, says nothing about that day.
     */
    private fun seen(conn: Sql, input: SeenUsualMealInput): Stored {
        val now = store.get(conn, Tables.usualMeals, input.id) ?: badRequest(ErrorCodes.VALIDATION, "usual meal ${input.id} does not exist")
        val then = input.rev?.takeIf { it != now.rev }?.let { store.snapshotAt(conn, Tables.usualMeals.name, now.id, it) } ?: return now
        return now.copy(data = Values.complete(Tables.usualMeals, then, now.data, store.now()))
    }

    /** Whether none of its foods is left: only possible when the usual meal does not use them any more. */
    private fun isGone(conn: Sql, usual: Stored) = foods(usual).isNotEmpty() && liveFoods(conn, usual).isEmpty()

    private fun foods(usual: Stored): List<String> = (usual.data[Tables.FOOD_IDS] as List<*>).map { it.toString() }

    private fun liveFoods(conn: Sql, usual: Stored): List<String> =
        foods(usual).filter { conn.queryOne("SELECT 1 FROM food_items WHERE id = ? AND deleted = 0", it) { true } == true }

    /**
     * Enters one usual meal on a day, whatever else was eaten around that time: the person asked for it. The entry of
     * that day comes back if there is one; if it was deleted, a new one is made under [UsualMealEntryInput.newId].
     */
    fun enterUsualMeal(id: String, input: UsualMealEntryInput): MealDto {
        val date = Validation.date(input.date)
        val time = input.timestamp?.let { Validation.timestamp(it, "timestamp") }
        if (input.newId != null && !Ids.isValid(input.newId)) badRequest(ErrorCodes.VALIDATION, "newId must be a lowercase UUID")
        return db.write { conn ->
            val usual = store.get(conn, Tables.usualMeals, id)?.takeUnless { it.deleted } ?: notFound("usual_meals/$id")
            val entry = enter(conn, usual, date, time, input.newId) ?: conflict(ErrorCodes.DELETED, "the entry of $date was deleted; send newId to make another")
            entry.toMealDto()
        }
    }

    /** The entry of [usual] on [date], made if there is none; null if it was deleted or moved to another day and there is no [newId]. */
    private fun enter(conn: Sql, usual: Stored, date: String, time: Long?, newId: String?): Stored? {
        val computed = Ids.usualMealEntryId(usual.id, date)
        val made = listOfNotNull(computed, newId).map { it to store.get(conn, Tables.mealEntries, it) }
        made.firstNotNullOfOrNull { (_, entry) -> entry?.takeIf { UsualMeals.isOn(it, date) } }?.let { return it }
        val id = made.firstOrNull { (_, entry) -> entry == null }?.first ?: return null
        val values = mapOf(
            "date" to date,
            "timestamp" to Validation.timestamp(time ?: UsualMeals.moment(usual, LocalDate.parse(date), zone), "timestamp"),
            "size" to usual.data["size"],
            "preparation" to usual.data["preparation"],
        )
        return entries.insert(conn, Tables.mealEntries, values, liveFoods(conn, usual), id)
    }

    private fun values(input: UsualMealInput): Row {
        // May be empty: two sides that each take one food out leave none.
        val foods = input.foodIds.distinct().sorted()
        if (foods.size > Rules.MAX_MEAL_FOODS) badRequest(ErrorCodes.VALIDATION, "too many foods")
        return mapOf(
            "name" to Validation.text(input.name, "name", Rules.NAME_MAX, required = true),
            "time" to time(input.time),
            Tables.FOOD_IDS to foods,
            "size" to Validation.oneOf(input.size, "size", Validation.MEAL_SIZES),
            "preparation" to Validation.oneOf(input.preparation, "preparation", Validation.MEAL_PREPARATIONS, nullable = true),
        )
    }

    /** `HH:mm`, to the minute. */
    private fun time(value: String): String = try {
        LocalTime.parse(value).withSecond(0).withNano(0).toString()
    } catch (_: DateTimeParseException) {
        badRequest(ErrorCodes.VALIDATION, "time must be HH:mm")
    }

    private fun rating(value: Int, field: String): Long = Validation.range(value.toLong(), field, Rules.DAY_RATING)!!
}
