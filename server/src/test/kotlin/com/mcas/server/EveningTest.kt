package com.mcas.server

import com.mcas.core.Ids
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.EveningDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealDto
import com.mcas.core.api.MealInput
import com.mcas.core.api.SeenUsualMealInput
import com.mcas.core.api.UsualMealDto
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.api.UsualMealInput
import com.mcas.core.service.WriteContext
import com.mcas.core.store.Tables
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The evening answer and the usual meals (ADR 0024). */
class EveningTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val day = "2026-11-20"

    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    private class World(val services: Services, val clock: TestClock) {
        val rice = services.entries.createFood(FoodInput("Reis")).id
        val pear = services.entries.createFood(FoodInput("Birne")).id
        val breakfast = services.evenings.createUsualMeal(UsualMealInput("Frühstück", "08:00", listOf(rice, pear), "SMALL", "FRESH")).id
        val dinner = services.evenings.createUsualMeal(UsualMealInput("Abendessen", "18:30", listOf(rice))).id

        /** Name of each usual meal with the time of its entry, `-` without one, `x` if it was taken out. */
        fun usual(date: String) = services.days.detail(date).let { detail ->
            detail.usualMeals.map { usual ->
                val time = detail.meals.find { it.id == usual.mealEntryId }?.let { java.time.Instant.ofEpochMilli(it.timestamp).atZone(ZoneId.of("Europe/Berlin")).toLocalTime() }
                "${usual.meal.name} ${time ?: if (usual.removed) "x" else "-"}"
            }
        }

        fun rev(date: String) = services.days.detail(date).dailyLog?.rev ?: 0
    }

    /** It is the evening of 20 November 2026. */
    private fun evening(block: World.() -> Unit) {
        val clock = TestClock(at(day, "21:00"))
        withServices(clock) { services, _ -> World(services, clock).block() }
    }

    private val asUsual = EveningInput(0, 0, 0)

    private fun seen(vararg usualMeals: String) = usualMeals.map { SeenUsualMealInput(it) }

    private fun phone(block: () -> EveningDto) = WriteContext.within(WriteContext("device:x", merge = true), block)

    @Test
    fun `everything as usual says so and enters what is not there yet`() = evening {
        assertEquals(listOf("Frühstück -", "Abendessen -"), usual(day))
        val answer = services.evenings.answer(day, asUsual.copy(usualMeals = seen(dinner, breakfast), baseRev = 0))
        assertEquals(listOf(0, 0, 0), answer.dailyLog.let { listOf(it.thirst, it.nightRating, it.complaints) })
        assertEquals(listOf("Frühstück 08:00", "Abendessen 18:30"), usual(day))
        val meal = services.days.detail(day).meals.first()
        assertEquals(MealDto(Ids.usualMealEntryId(breakfast, day), day, at(day, "08:00"), "SMALL", "FRESH", null, listOf(rice, pear).sorted(), meal.rev, clock.now(), clock.now()), meal)

        // The same answer again, after a lost reply or from another device: nothing twice.
        clock.advance(60_000)
        val again = services.evenings.answer(day, asUsual.copy(thirst = 1, usualMeals = seen(breakfast, dinner)))
        assertEquals(answer.meals.map { it.id to it.rev }.toSet(), again.meals.map { it.id to it.rev }.toSet())
        assertEquals(1, again.dailyLog.thirst)
        assertEquals(2, services.days.detail(day).meals.size)
        val merging = WriteContext("device:x", merge = true)
        assertEquals(again.dailyLog.rev, WriteContext.within(merging) { services.evenings.answer(day, asUsual.copy(thirst = 1)) }.dailyLog.rev, "nothing to write")
    }

    @Test
    fun `a meal around that time stands for the usual one, a snack does not`() = evening {
        val brunch = services.entries.createMeal(MealInput(day, at(day, "09:50"), foodIds = listOf(pear)))
        services.entries.createMeal(MealInput(day, at(day, "18:00"), "SNACK", foodIds = listOf(pear)))
        assertEquals(listOf("Frühstück 09:50", "Abendessen -"), usual(day))
        val answer = services.evenings.answer(day, asUsual.copy(usualMeals = seen(breakfast, dinner)))
        assertEquals(listOf(brunch.id, Ids.usualMealEntryId(dinner, day)), answer.meals.map { it.id })
        assertEquals(3, services.days.detail(day).meals.size)
    }

    @Test
    fun `what the person took out of the day stays out until they ask for it`() = evening {
        val entry = services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day, at(day, "07:20")))
        assertEquals(at(day, "07:20"), entry.timestamp)
        assertEquals(entry, services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day)), "there already")
        services.entries.delete(Tables.mealEntries, entry.id, entry.rev)
        assertEquals(listOf("Frühstück x", "Abendessen -"), usual(day))
        assertEquals(emptyList(), services.evenings.answer(day, asUsual.copy(usualMeals = seen(breakfast))).meals)
        assertApiError(409, "deleted") { services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day)) }

        val newId = Ids.newId()
        val second = services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day, newId = newId))
        assertEquals(newId, second.id)
        assertEquals(second, services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day, newId = newId)), "a repeated call")
        assertEquals(listOf("Frühstück 08:00", "Abendessen -"), usual(day))
        // Other days are not concerned.
        assertEquals(listOf("Frühstück -", "Abendessen -"), usual("2026-11-19"))
    }

    @Test
    fun `asked for by itself it is entered whatever else was eaten`() = evening {
        services.entries.createMeal(MealInput(day, at(day, "08:30"), foodIds = listOf(pear)))
        services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day))
        assertEquals(2, services.days.detail(day).meals.size)
        assertEquals("Frühstück 08:00", usual(day).first())
    }

    @Test
    fun `the answer is saved as a whole or not at all`() = evening {
        assertApiError(400, "validation") { services.evenings.answer(day, asUsual.copy(usualMeals = seen(breakfast, Ids.newId()))) }
        assertApiError(400, "validation") { services.evenings.answer(day, asUsual.copy(complaints = 2, usualMeals = seen(breakfast))) }
        assertNull(services.days.detail(day).dailyLog)
        assertEquals(listOf("Frühstück -", "Abendessen -"), usual(day))
    }

    @Test
    fun `an answer never replaces one that the person has not seen`() = evening {
        val before = rev(day)
        // What else changed in the check-in does not matter to it.
        services.entries.patchDailyLog(day, JsonObject(mapOf("energyLevel" to JsonPrimitive(1))))
        val first = services.evenings.answer(day, EveningInput(0, 1, 1, baseRev = before)).dailyLog
        assertEquals(1 to 1, first.energyLevel to first.complaints)
        // From the web app, and from a phone that merges everything else.
        for (answer in listOf<(() -> EveningDto) -> EveningDto>({ it() }, ::phone)) {
            assertApiError(409, "stale") { answer { services.evenings.answer(day, asUsual.copy(usualMeals = seen(breakfast), baseRev = before)) } }
            assertEquals(listOf("Frühstück -", "Abendessen -"), usual(day))
            assertEquals(first.complaints, answer { services.evenings.answer(day, EveningInput(0, 1, 1, baseRev = before)) }.dailyLog.complaints, "said the same")
        }
        assertEquals(0, services.evenings.answer(day, asUsual.copy(baseRev = rev(day))).dailyLog.complaints)
    }

    @Test
    fun `a check-in that was deleted starts over`() = evening {
        services.evenings.answer(day, EveningInput(1, 1, 1))
        // Only an import that replaces everything deletes one.
        services.db.write { services.store.tombstone(it, Tables.dailyLogs, Ids.dailyLogId(day), "import") }
        assertNull(services.days.detail(day).dailyLog)
        val log = services.evenings.answer(day, asUsual.copy(baseRev = 0)).dailyLog
        assertEquals(listOf(0, 0, 0), listOf(log.thirst, log.nightRating, log.complaints))
        // The same for any other field.
        services.db.write { services.store.tombstone(it, Tables.dailyLogs, Ids.dailyLogId(day), "import") }
        assertEquals(1, services.entries.patchDailyLog(day, JsonObject(mapOf("energyLevel" to JsonPrimitive(1))), baseRev = 0).energyLevel)
    }

    @Test
    fun `an answer that arrives late enters what the person saw`() = evening {
        fun usual(id: String) = services.entries.catalog().usualMeals.first { it.id == id }
        val yesterday = "2026-11-19"
        val then = usual(breakfast)
        services.evenings.updateUsualMeal(breakfast, UsualMealInput("Frühstück", "09:30", listOf(pear), "LARGE", baseRev = then.rev))
        val entry = services.evenings.answer(yesterday, asUsual.copy(usualMeals = listOf(SeenUsualMealInput(breakfast, then.rev)))).meals.single()
        assertEquals(Triple(at(yesterday, "08:00"), listOf(rice, pear).sorted(), "SMALL"), Triple(entry.timestamp, entry.foodIds, entry.size))
        // A version nobody knows, from before the data was replaced: as it is now.
        val unknown = services.evenings.answer("2026-11-18", asUsual.copy(usualMeals = listOf(SeenUsualMealInput(breakfast, 999_999)))).meals.single()
        assertEquals(at("2026-11-18", "09:30"), unknown.timestamp)

        // Deleted since. What was eaten around that time stands for it all the same, and without its foods nothing is left to enter.
        val brunch = services.entries.createMeal(MealInput(yesterday, at(yesterday, "18:10"), foodIds = listOf(pear)))
        services.entries.delete(Tables.usualMeals, dinner, usual(dinner).rev)
        assertEquals(listOf(brunch.id), services.evenings.answer(yesterday, asUsual.copy(usualMeals = seen(dinner))).meals.map { it.id })
        assertEquals(listOf(rice), services.evenings.answer("2026-11-17", asUsual.copy(usualMeals = seen(dinner))).meals.single().foodIds)
        val soup = services.entries.createFood(FoodInput("Suppe"))
        val lunch = services.evenings.createUsualMeal(UsualMealInput("Mittag", "12:30", listOf(soup.id)))
        services.entries.delete(Tables.usualMeals, lunch.id, lunch.rev)
        services.entries.delete(Tables.foodItems, soup.id, soup.rev)
        assertEquals(emptyList(), services.evenings.answer(day, asUsual.copy(usualMeals = seen(lunch.id))).meals)
    }

    @Test
    fun `an entry moved to another day is gone from this one`() = evening {
        val entry = services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day))
        services.entries.updateMeal(entry.id, MealInput("2026-11-19", at("2026-11-19", "08:00"), foodIds = listOf(rice), baseRev = entry.rev))
        assertEquals("Frühstück x", usual(day).first())
        assertEquals(emptyList(), services.evenings.answer(day, asUsual.copy(usualMeals = seen(breakfast))).meals)
        assertEquals(day, services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput(day, newId = Ids.newId())).date)
        assertApiError(400, "validation") { services.evenings.enterUsualMeal(breakfast, UsualMealEntryInput("1970-01-01")) }
    }

    @Test
    fun `entries are the person's own once they are made`() = evening {
        services.evenings.answer(day, asUsual.copy(usualMeals = seen(breakfast, dinner)))
        val rev = services.entries.catalog().usualMeals.first { it.id == breakfast }.rev
        val changed = services.evenings.updateUsualMeal(breakfast, UsualMealInput("Frühstück", "07:30", listOf(rice), "LARGE", baseRev = rev))
        assertEquals("07:30" to listOf(rice), changed.time to changed.foodIds)
        assertEquals(listOf("Frühstück 08:00", "Abendessen 18:30"), usual(day), "what was eaten stays")
        assertApiError(409, "stale") { services.evenings.updateUsualMeal(breakfast, UsualMealInput("Frühstück", "07:30", baseRev = rev)) }
        // Moved to another time by hand it is still that meal.
        val entry = services.days.detail(day).meals.first { it.id == Ids.usualMealEntryId(dinner, day) }
        services.entries.updateMeal(entry.id, MealInput(day, at(day, "13:00"), foodIds = listOf(pear), baseRev = entry.rev))
        assertEquals(listOf("Frühstück 08:00", "Abendessen 13:00"), usual(day))

        // A food of a usual meal is in use; without the usual meal only its entries keep it.
        assertApiError(409, "in_use") { services.entries.delete(Tables.foodItems, rice, services.entries.catalog().foods.first { it.id == rice }.rev) }
        services.entries.delete(Tables.usualMeals, dinner, services.entries.catalog().usualMeals.first { it.id == dinner }.rev)
        assertEquals(listOf("Frühstück 08:00"), usual(day))
        assertEquals(2, services.days.detail(day).meals.size)
        // Answered on a phone that did not know yet: the person did eat that.
        val yesterday = services.evenings.answer("2026-11-19", asUsual.copy(usualMeals = seen(dinner)))
        assertEquals(listOf(rice), yesterday.meals.single().foodIds)
        assertApiError(404, "not_found") { services.evenings.enterUsualMeal(dinner, UsualMealEntryInput("2026-11-18")) }
    }

    @Test
    fun `an import never touches usual meals, and what they need stays`() = evening {
        services.imports.import(Fixtures.appBackup, ImportMode.REPLACE)
        val catalog = services.entries.catalog()
        assertEquals(listOf("Frühstück", "Abendessen"), catalog.usualMeals.map { it.name })
        assertEquals(listOf(false, false), listOf(rice, pear).map { id -> catalog.foods.first { it.id == id }.isActive }, "kept archived")
    }

    @Test
    fun `over HTTP`() = apiTest(TestClock(at(day, "21:00"))) { client, services ->
        val rice = services.entries.createFood(FoodInput("Reis")).id
        val created = client.post("/api/usual-meals") {
            contentType(ContentType.Application.Json)
            setBody(UsualMealInput("Frühstück", "08:00", listOf(rice)))
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val usual = created.body<UsualMealDto>()
        assertEquals(listOf(usual), client.get("/api/catalog").body<CatalogDto>().usualMeals)
        val answer = client.put("/api/days/$day/evening") {
            contentType(ContentType.Application.Json)
            setBody(asUsual.copy(nightRating = 1, usualMeals = seen(usual.id)))
        }
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals(1, answer.body<EveningDto>().dailyLog.nightRating)
        val detail = client.get("/api/days/$day").body<DayDetailDto>()
        assertEquals(detail.meals.single().id, detail.usualMeals.single().mealEntryId)
        val entry = client.post("/api/usual-meals/${usual.id}/entries") {
            contentType(ContentType.Application.Json)
            setBody(UsualMealEntryInput("2026-11-19"))
        }
        assertEquals(HttpStatusCode.OK, entry.status)
        assertNotEquals(detail.meals.single().id, entry.body<MealDto>().id)
        assertTrue(client.put("/api/days/20.11.2026/evening") { contentType(ContentType.Application.Json); setBody(asUsual) }.status == HttpStatusCode.BadRequest)
    }
}
