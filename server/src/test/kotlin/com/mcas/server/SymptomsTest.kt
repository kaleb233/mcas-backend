package com.mcas.server

import com.mcas.server.analysis.EpisodeSpan
import com.mcas.server.analysis.ReactionEvent
import com.mcas.server.analysis.ReactionSource
import com.mcas.server.analysis.Reactions
import com.mcas.server.api.ApiException
import com.mcas.server.api.DaySummaryDto
import com.mcas.server.api.EpisodeDto
import com.mcas.server.api.EpisodeInput
import com.mcas.server.api.EpisodeSummaryDto
import com.mcas.server.api.MealInput
import com.mcas.server.api.NightEntryInput
import com.mcas.server.api.SymptomDefInput
import com.mcas.server.api.SymptomEntryDto
import com.mcas.server.api.SymptomEntryInput
import com.mcas.server.api.TagInput
import com.mcas.server.api.TimelineDto
import com.mcas.server.db.Seeds
import com.mcas.server.db.Tables
import com.mcas.server.db.exec
import com.mcas.server.db.queryOne
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SymptomsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `seeds are deterministic, idempotent and never come back after deletion`() = withServices { services, _ ->
        val count = services.db.read { it.queryOne("SELECT COUNT(*) FROM symptom_defs") { rs -> rs.getInt(1) } }
        assertEquals(Seeds.symptoms.size, count)
        assertEquals(Seeds.symptomId("flush"), services.entries.catalog().symptoms.first { it.seedKey == "flush" }.id)
        assertEquals(0, services.db.write { Seeds.ensure(it, services.store) })

        val flush = services.entries.catalog().symptoms.first { it.seedKey == "flush" }
        services.entries.delete(Tables.symptomDefs, flush.id, flush.rev)
        assertEquals(0, services.db.write { Seeds.ensure(it, services.store) })
        assertTrue(services.entries.catalog().symptoms.none { it.seedKey == "flush" })
    }

    @Test
    fun `built-in symptoms keep a localized name, own symptoms need one`() = withServices { services, _ ->
        val hives = services.entries.catalog().symptoms.first { it.seedKey == "hives" }
        val renamed = services.entries.updateSymptomDef(hives.id, SymptomDefInput(name = "Nesselsucht", organSystem = "SKIN", baseRev = hives.rev))
        assertEquals("Nesselsucht", renamed.name)
        val reset = services.entries.updateSymptomDef(hives.id, SymptomDefInput(name = null, organSystem = "SKIN", baseRev = renamed.rev))
        assertNull(reset.name)
        assertFailsWith<ApiException> { services.entries.createSymptomDef(SymptomDefInput(name = null, organSystem = "GI")) }
        val own = services.entries.createSymptomDef(SymptomDefInput(name = "Zungenbrennen", organSystem = "GI"))
        assertNull(own.seedKey)
    }

    @Test
    fun `burden and reaction count per day`() = withServices { services, _ ->
        val day = "2026-11-10"
        val flush = Seeds.symptomId("flush")
        val itching = Seeds.symptomId("itching")
        val nausea = Seeds.symptomId("nausea")
        services.entries.createSymptomEntry(SymptomEntryInput(day, at(day, "12:30"), symptomDefId = flush, severity = 2))
        services.entries.createSymptomEntry(SymptomEntryInput(day, at(day, "13:40"), symptomDefId = itching, severity = 3))
        services.entries.createSymptomEntry(SymptomEntryInput(day, at(day, "14:00"), symptomDefId = nausea, severity = 1))
        services.entries.createEpisode(EpisodeInput(day, at(day, "21:00"), at(day, "22:30"), grade = 3))

        val summary = services.days.summaries(day, day).single()
        assertEquals(3 + 1, summary.symptomBurden)
        assertEquals(2, summary.reactionCount)
        assertEquals(3, summary.maxEpisodeGrade)
    }

    @Test
    fun `a replace import leaves server-only symptoms and reactions alone`() = withServices { services, dir ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val entry = services.entries.createSymptomEntry(SymptomEntryInput("2026-11-20", at("2026-11-20", "15:00"), symptomDefId = Seeds.symptomId("flush")))
        val episode = services.entries.createEpisode(EpisodeInput("2026-11-20", at("2026-11-20", "15:00"), grade = 2))
        services.imports.import(Fixtures.appBackup, ImportMode.REPLACE)
        services.db.read { conn ->
            assertEquals(0, conn.queryOne("SELECT deleted FROM symptom_entries WHERE id = ?", entry.id) { it.getInt(1) })
            assertEquals(0, conn.queryOne("SELECT deleted FROM episodes WHERE id = ?", episode.id) { it.getInt(1) })
            assertEquals(Seeds.symptoms.size, conn.queryOne("SELECT COUNT(*) FROM symptom_defs WHERE deleted = 0") { it.getInt(1) })
        }
        val zip = dir.resolve("app.zip")
        Files.newOutputStream(zip).use(services.exports::writeAppCsvZip)
        val names = ZipInputStream(Files.newInputStream(zip)).use { input ->
            generateSequence { input.nextEntry?.name }.toList()
        }
        assertTrue(names.none { it.startsWith("symptom") || it.startsWith("episodes") }, names.toString())
        assertTrue("tags.csv" in names)
    }

    @Test
    fun `a mapped symptom tag counts in its organ system`() = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val flushTag = services.entries.catalog().tags.first { it.name == "Flush" }
        services.entries.updateTag(
            flushTag.id,
            TagInput(flushTag.name, flushTag.category, symptomDefId = Seeds.symptomId("flush"), baseRev = flushTag.rev),
        )
        val day = services.db.read { conn ->
            conn.queryOne("SELECT date FROM day_tags WHERE tagId = ? AND deleted = 0 LIMIT 1", flushTag.id) { it.getString(1) }!!
        }
        val summary = services.days.summaries(day, day).single()
        assertTrue(summary.symptomBurden >= 2)
        assertTrue(summary.reactionCount >= 1)
    }

    @Test
    fun `reactions cluster with a 2 h link and a 6 h cap, episodes absorb their symptoms`() {
        val h = Reactions.HOUR
        fun event(hour: Double, id: String) =
            ReactionEvent((hour * h).toLong(), "d", ReactionSource.SYMPTOM, 2, "SKIN", id)
        val chain = listOf(event(0.0, "a"), event(1.5, "b"), event(3.0, "c"), event(4.5, "d"), event(6.5, "e"))
        val clustered = Reactions.cluster(chain, emptyList())
        assertEquals(listOf(listOf("a", "b", "c", "d"), listOf("e")), clustered.map { r -> r.events.map { it.refId } })

        val withEpisode = Reactions.cluster(
            listOf(event(9.5, "before"), event(10.5, "during"), event(13.0, "tail"), event(16.0, "later")),
            listOf(EpisodeSpan("ep", "d", 10 * h, 11 * h, 3)),
        )
        assertEquals(2, withEpisode.size)
        assertEquals(setOf("ep", "before", "during", "tail"), withEpisode[0].events.map { it.refId }.toSet())
        assertEquals(3, withEpisode[0].grade)
    }

    @Test
    fun `symptoms, episodes and the timeline over http`() = apiTest { client, services ->
        val day = "2026-11-12"
        val food = services.entries.createFood(com.mcas.server.api.FoodInput(name = "Tomate", category = "VEGETABLE"))
        services.entries.createMeal(MealInput(day, at(day, "12:00"), foodIds = listOf(food.id)))
        val wake = at(day, "03:00")
        val night = services.entries.createNightEntry(NightEntryInput(day, wake))
        services.db.write { conn ->
            conn.exec("UPDATE night_entries SET createdAt = ? WHERE id = ?", wake + 24L * Reactions.HOUR + 5 * 60_000, night.id)
        }

        val created = client.post("/api/symptom-entries") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", day); put("timestamp", at(day, "14:30")); put("symptomDefId", Seeds.symptomId("flush")); put("severity", 3)
                put("timeApprox", true)
            })
        }.body<SymptomEntryDto>()
        assertEquals(true, created.timeApprox)
        val badSeverity = client.post("/api/symptom-entries") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("date", day); put("timestamp", at(day, "14:30")); put("symptomDefId", Seeds.symptomId("flush")); put("severity", 5) })
        }
        assertEquals(HttpStatusCode.BadRequest, badSeverity.status)

        val episode = client.post("/api/episodes") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", day); put("startTime", at(day, "14:20")); put("endTime", at(day, "16:00")); put("grade", 2)
                put("suspectedFoodIds", JsonArray(listOf(JsonPrimitive(food.id))))
            })
        }.body<EpisodeDto>()
        assertEquals(listOf(food.id), episode.suspectedFoodIds)
        client.put("/api/symptom-entries/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("date", day); put("timestamp", created.timestamp); put("symptomDefId", created.symptomDefId); put("severity", 3)
                put("episodeId", episode.id); put("baseRev", created.rev)
            })
        }

        val list = client.get("/api/episodes?from=2026-11-01&to=2026-11-30").body<List<EpisodeSummaryDto>>()
        assertEquals(listOf(created.id), list.single().symptomEntryIds)

        val timeline = client.get("/api/timeline?from=${episode.startTime - 72 * Reactions.HOUR}&to=${episode.startTime + 24 * Reactions.HOUR}").body<TimelineDto>()
        assertEquals(1, timeline.meals.size)
        assertEquals(listOf(night.id), timeline.shiftedNightIds)
        assertEquals(wake + 24 * Reactions.HOUR, timeline.nightEntries.single().wakeTime)

        val patched = client.patch("/api/daily-logs/$day") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("symptomFree", true) })
        }
        assertEquals(HttpStatusCode.OK, patched.status)
        val summary = client.get("/api/days?from=$day&to=$day").body<List<DaySummaryDto>>().single()
        assertEquals(true, summary.dailyLog?.symptomFree)
        assertEquals(1, summary.reactionCount)

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/episodes/${episode.id}?baseRev=${episode.rev}").status)
        val detached = services.db.read { conn -> conn.queryOne("SELECT episodeId FROM symptom_entries WHERE id = ?", created.id) { it.getString(1) } }
        assertNull(detached)
    }
}
