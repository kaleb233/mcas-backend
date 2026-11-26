package com.mcas.server

import com.mcas.server.api.CatalogDto
import com.mcas.server.api.ChangeLogDto
import com.mcas.server.api.ContainerDto
import com.mcas.server.api.DailyLogDto
import com.mcas.server.api.DayDetailDto
import com.mcas.server.api.DaySummaryDto
import com.mcas.server.api.DrinkDto
import com.mcas.server.api.ErrorDto
import com.mcas.server.api.FoodDto
import com.mcas.server.api.ImportReportDto
import com.mcas.server.api.InfoDto
import com.mcas.server.api.MealDto
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiTest {
    @Test
    fun `setup, session and csrf rules`() = apiTest { client, _ ->
        val info = client.get("/api/info").body<InfoDto>()
        assertEquals(false, info.needsSetup)
        assertEquals("tester", client.get("/api/auth/me").body<com.mcas.server.api.UserDto>().username)

        val again = client.post("/api/setup") {
            contentType(ContentType.Application.Json)
            setBody(mapOf("username" to "x", "password" to "yyyyyyyyyy"))
        }
        assertEquals(HttpStatusCode.Conflict, again.status)

        val anonymous = createClient { }
        assertEquals(HttpStatusCode.Unauthorized, anonymous.get("/api/catalog").status)
        val forged = client.post("/api/containers") {
            header("X-Requested-With", "")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("name", "Glas"); put("volumeMl", 250) })
        }
        assertEquals(HttpStatusCode.Forbidden, forged.status)

        assertEquals(HttpStatusCode.NoContent, client.post("/api/auth/logout").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/auth/me").status)
        val wrong = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(mapOf("username" to "tester", "password" to "nope-nope"))
        }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        assertEquals("invalid_credentials", wrong.body<ErrorDto>().error)
        val ok = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(mapOf("username" to "TESTER", "password" to "correct-horse"))
        }
        assertEquals(HttpStatusCode.OK, ok.status)
        assertEquals(HttpStatusCode.OK, client.get("/api/auth/me").status)
    }

    @Test
    fun `login is rate limited after repeated failures`() = apiTest { client, _ ->
        client.post("/api/auth/logout")
        repeat(10) {
            client.post("/api/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(mapOf("username" to "tester", "password" to "wrong-$it"))
            }
        }
        val blocked = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(mapOf("username" to "tester", "password" to "correct-horse"))
        }
        assertEquals(HttpStatusCode.TooManyRequests, blocked.status)
    }

    @Test
    fun `entries crud with baseRev conflicts`() = apiTest { client, _ ->
        val glass = client.post("/api/containers") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("name", "Glas"); put("volumeMl", 250) })
        }.body<ContainerDto>()
        val drink = client.post("/api/drinks") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", "2026-11-26"); put("timestamp", 1_795_700_000_000); put("containerId", glass.id); put("volumeMl", 250)
            })
        }
        assertEquals(HttpStatusCode.Created, drink.status)
        val created = drink.body<DrinkDto>()

        val updated = client.put("/api/drinks/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", "2026-11-26"); put("timestamp", created.timestamp); put("volumeMl", 300); put("baseRev", created.rev)
            })
        }.body<DrinkDto>()
        assertEquals(300, updated.volumeMl)
        assertNull(updated.containerId)

        val stale = client.put("/api/drinks/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", "2026-11-26"); put("timestamp", created.timestamp); put("volumeMl", 100); put("baseRev", created.rev)
            })
        }
        assertEquals(HttpStatusCode.Conflict, stale.status)
        assertEquals("stale", stale.body<ErrorDto>().error)

        val history = client.get("/api/history/drink_entries/${created.id}").body<List<ChangeLogDto>>()
        assertEquals(2, history.size)

        assertEquals(HttpStatusCode.Conflict, client.delete("/api/drinks/${created.id}?baseRev=${created.rev}").status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/drinks/${created.id}?baseRev=${updated.rev}").status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/drinks/${created.id}?baseRev=${updated.rev}").status)
        val day = client.get("/api/days/2026-11-26").body<DayDetailDto>()
        assertTrue(day.drinks.isEmpty())
    }

    @Test
    fun `meals keep their foods and catalog items in use cannot be deleted`() = apiTest { client, _ ->
        val food = client.post("/api/foods") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("name", "Reis"); put("category", "GRAIN") })
        }.body<FoodDto>()
        val meal = client.post("/api/meals") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", "2026-11-26"); put("timestamp", 1_795_700_000_000); put("preparation", "LEFTOVER")
                put("foodIds", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(food.id))))
            })
        }.body<MealDto>()
        assertEquals(listOf(food.id), meal.foodIds)
        assertEquals("LEFTOVER", meal.preparation)

        val inUse = client.delete("/api/foods/${food.id}?baseRev=${food.rev}")
        assertEquals(HttpStatusCode.Conflict, inUse.status)
        assertEquals("in_use", inUse.body<ErrorDto>().error)

        val invalid = client.post("/api/meals") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("date", "2026-11-26"); put("timestamp", 1_795_700_000_000); put("size", "HUGE") })
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        val catalog = client.get("/api/catalog").body<CatalogDto>()
        assertEquals(1, catalog.foods.size)
    }

    @Test
    fun `daily log patch sets and clears single fields`() = apiTest { client, _ ->
        val first = client.patch("/api/daily-logs/2026-11-26") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("energyLevel", -2); put("urinSG", 1.015); put("comment", "Flush nach Tomate") })
        }.body<DailyLogDto>()
        assertEquals(-2, first.energyLevel)
        val second = client.patch("/api/daily-logs/2026-11-26") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("comment", kotlinx.serialization.json.JsonNull); put("weightMorningKg", 61.9) })
        }.body<DailyLogDto>()
        assertEquals(first.id, second.id)
        assertEquals(-2, second.energyLevel)
        assertNull(second.comment)
        assertEquals(61.9, second.weightMorningKg)
        val bad = client.patch("/api/daily-logs/2026-11-26") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("energyLevel", 7) })
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test
    fun `upload import over http and day summaries`() = apiTest { client, _ ->
        val report = client.post("/api/import?mode=merge") {
            contentType(ContentType.Application.OctetStream)
            setBody(Files.readAllBytes(Fixtures.appBackup))
        }
        assertEquals(HttpStatusCode.OK, report.status)
        assertEquals(409, report.body<ImportReportDto>().tables.first { it.table == "meal_entries" }.inserted)

        val days = client.get("/api/days?from=2026-11-01&to=2026-11-20").body<List<DaySummaryDto>>()
        assertEquals(20, days.size)
        val last = days.last()
        assertEquals("2026-11-20", last.date)
        assertTrue(last.fluidDayMl > 1000)
        assertNotNull(last.dailyLog)

        val export = client.get("/api/export/app-csv")
        assertEquals(HttpStatusCode.OK, export.status)
        assertTrue(export.headers["Content-Disposition"]!!.contains("mcas-tracker-"))
        val unknown = client.get("/api/does-not-exist")
        assertEquals(HttpStatusCode.NotFound, unknown.status)
    }
}
