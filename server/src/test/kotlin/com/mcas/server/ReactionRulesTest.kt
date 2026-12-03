package com.mcas.server

import com.mcas.core.api.API_REVISION
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.InfoDto
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TagInput
import com.mcas.server.api.ApiException
import com.mcas.server.db.Seeds
import com.mcas.server.db.Tables
import com.mcas.core.store.queryOne
import com.mcas.server.importexport.ImportMode
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Suspects of a reaction and the "discuss with a doctor" flag (ADR 0008), as clients rely on them. */
class ReactionRulesTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val day = "2026-11-20"

    private fun at(time: String) = LocalDateTime.parse("${day}T$time").atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `a food or tag named as a suspect is in use and cannot be deleted`(): Unit = withServices { services, _ ->
        val food = services.entries.createFood(FoodInput("Tomate"))
        val tag = services.entries.createTag(TagInput("Stress", category = "TRIGGER"))
        val episode = services.entries.createEpisode(
            EpisodeInput(day, at("15:00"), grade = 2, suspectedFoodIds = listOf(food.id), suspectedTagIds = listOf(tag.id)),
        )
        val foodError = assertFailsWith<ApiException> { services.entries.delete(Tables.foodItems, food.id, food.rev) }
        assertEquals("in_use", foodError.code)
        assertEquals("in_use", assertFailsWith<ApiException> { services.entries.delete(Tables.tags, tag.id, tag.rev) }.code)

        val cleared = services.entries.updateEpisode(episode.id, EpisodeInput(day, at("15:00"), grade = 2, baseRev = episode.rev))
        assertTrue(cleared.suspectedFoodIds.isEmpty())
        services.entries.delete(Tables.foodItems, food.id, food.rev)
        services.entries.delete(Tables.tags, tag.id, tag.rev)
    }

    @Test
    fun `suspects that already dangle never block saving, new ones must exist`(): Unit = withServices { services, _ ->
        val kept = services.entries.createFood(FoodInput("Parmesan"))
        val gone = services.entries.createFood(FoodInput("Rotwein"))
        val episode = services.entries.createEpisode(EpisodeInput(day, at("15:00"), grade = 2, suspectedFoodIds = listOf(kept.id)))
        // Deleted before suspects counted as use (or by an import): the reaction still names it.
        services.db.write { conn -> services.store.tombstone(conn, Tables.foodItems, kept.id, "test") }
        services.db.write { conn -> services.store.tombstone(conn, Tables.foodItems, gone.id, "test") }

        val saved = services.entries.updateEpisode(
            episode.id,
            EpisodeInput(day, at("15:00"), grade = 3, suspectedFoodIds = listOf(kept.id), comment = "später", baseRev = episode.rev),
        )
        assertEquals(3, saved.grade)
        assertEquals(listOf(kept.id), saved.suspectedFoodIds)

        val added = assertFailsWith<ApiException> {
            services.entries.updateEpisode(
                episode.id,
                EpisodeInput(day, at("15:00"), grade = 3, suspectedFoodIds = listOf(kept.id, gone.id), baseRev = saved.rev),
            )
        }
        assertEquals("validation", added.code)
    }

    @Test
    fun `an import brings back a deleted food that a reaction suspects, archived`(): Unit = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val food = services.entries.catalog().foods.first()
        services.entries.createEpisode(EpisodeInput(day, at("15:00"), grade = 2, suspectedFoodIds = listOf(food.id)))
        services.db.write { conn -> services.store.tombstone(conn, Tables.foodItems, food.id, "test") }

        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        services.db.read { conn ->
            assertEquals(0, conn.queryOne("SELECT deleted FROM food_items WHERE id = ?", food.id) { it.getInt(1) })
            assertEquals(0, conn.queryOne("SELECT isActive FROM food_items WHERE id = ?", food.id) { it.getInt(1) })
        }
    }

    @Test
    fun `reactions carry the doctor flag of their analysis cluster`(): Unit = apiTest { client, services ->
        // Ended reactions: an open one spans 6 h and would take in the next reaction's symptoms.
        val mild = services.entries.createEpisode(EpisodeInput(day, at("08:00"), endTime = at("08:30"), grade = 1))
        services.entries.createSymptomEntry(SymptomEntryInput(day, at("08:10"), symptomDefId = Seeds.symptomId("flush"), severity = 2))
        val airway = services.entries.createEpisode(EpisodeInput(day, at("12:00"), endTime = at("12:40"), grade = 1))
        services.entries.createSymptomEntry(SymptomEntryInput(day, at("12:20"), symptomDefId = Seeds.symptomId("dyspnea"), severity = 2))
        val severe = services.entries.createEpisode(EpisodeInput(day, at("18:00"), grade = 3))

        // Lasts into the third day; its airway symptom comes on the last one.
        val long = services.entries.createEpisode(
            EpisodeInput("2026-11-18", LocalDateTime.parse("2026-11-18T09:00").atZone(zone).toInstant().toEpochMilli(),
                endTime = at("06:00"), grade = 2),
        )
        services.entries.createSymptomEntry(SymptomEntryInput(day, at("05:30"), symptomDefId = Seeds.symptomId("dyspnea"), severity = 2))

        val flags = client.get("/api/episodes?from=$day&to=$day").body<List<EpisodeSummaryDto>>().associate { it.episode.id to it.critical }
        assertFalse(flags.getValue(mild.id))
        assertTrue(flags.getValue(airway.id))
        assertTrue(flags.getValue(severe.id))
        val earlier = client.get("/api/episodes?from=2026-11-18&to=2026-11-18").body<List<EpisodeSummaryDto>>().single()
        assertEquals(long.id, earlier.episode.id)
        assertTrue(earlier.critical)
    }

    @Test
    fun `info names the revision of the api`(): Unit = apiTest { client, _ ->
        val info = client.get("/api/info")
        assertEquals(HttpStatusCode.OK, info.status)
        assertEquals(API_REVISION, info.body<InfoDto>().apiRevision)
    }
}
