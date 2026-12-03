package com.mcas.server

import com.mcas.core.Ids
import com.mcas.core.api.AttachmentDto
import com.mcas.core.api.DailyLogDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.FoodDto
import com.mcas.core.api.LabResultDto
import com.mcas.core.api.MealDto
import com.mcas.core.api.MedicationDefDto
import com.mcas.core.api.OverviewDto
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.StandTestDto
import com.mcas.core.api.TagDto
import com.mcas.core.api.TimelineDto
import com.mcas.core.store.query
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Writes from offline-capable clients (ADR 0018): client ids, repeats, field-wise merge, final deletions. */
class ClientWritesTest {
    private val day = "2026-11-20"
    /** 2026-11-20, 10:00 in Berlin. */
    private val t0 = 1_795_165_200_000L

    private suspend fun ApplicationTestBuilder.device(web: HttpClient): Pair<HttpClient, String> {
        val anonymous = createClient {
            install(ContentNegotiation) { json(AppJson) }
            defaultRequest { header("X-Requested-With", "mcas") }
        }
        val code = web.post("/api/devices/pairing").body<PairingCodeDto>().code
        val paired = anonymous.post("/api/devices/pair") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("code", code); put("deviceName", "Testhandy") })
        }.body<PairResultDto>()
        val client = createClient {
            install(ContentNegotiation) { json(AppJson) }
            defaultRequest {
                header("X-Requested-With", "mcas")
                header(HttpHeaders.Authorization, "Bearer ${paired.token}")
                header("X-Mcas-Merge", "fields")
            }
        }
        return client to paired.deviceId
    }

    private suspend fun HttpClient.send(method: String, path: String, body: JsonObjectBuilder.() -> Unit = {}): HttpResponse {
        val json = buildJsonObject(body)
        return when (method) {
            "POST" -> post(path) { contentType(ContentType.Application.Json); setBody(json) }
            "PUT" -> put(path) { contentType(ContentType.Application.Json); setBody(json) }
            else -> patch(path) { contentType(ContentType.Application.Json); setBody(json) }
        }
    }

    private fun drink(id: String? = null, volume: Int = 250, comment: String? = null, baseRev: Long? = null, createdAt: Long? = null): JsonObjectBuilder.() -> Unit = {
        id?.let { put("id", it) }
        put("date", day)
        put("timestamp", t0)
        put("volumeMl", volume)
        comment?.let { put("comment", it) }
        baseRev?.let { put("baseRev", it) }
        createdAt?.let { put("createdAt", it) }
    }

    private suspend fun HttpResponse.error() = body<ErrorDto>().error

    @Test
    fun `a create with a client id can be repeated without a duplicate`() = apiTest { web, services ->
        val (phone, _) = device(web)
        val id = Ids.newId()
        val first = phone.send("POST", "/api/drinks", drink(id))
        assertEquals(HttpStatusCode.Created, first.status)
        val created = first.body<DrinkDto>()
        assertEquals(id, created.id)

        val repeated = phone.send("POST", "/api/drinks", drink(id)).body<DrinkDto>()
        assertEquals(created.rev, repeated.rev)
        assertEquals(1, services.db.read { conn -> conn.query("SELECT 1 FROM drink_entries WHERE id = ?", id) { true } }.size)

        assertEquals("id_conflict", phone.send("POST", "/api/drinks", drink(id, volume = 500)).error())
        assertEquals("validation", phone.send("POST", "/api/drinks", drink("NOT-A-UUID")).error())

        assertEquals(HttpStatusCode.NoContent, phone.delete("/api/drinks/$id?baseRev=${created.rev}").status)
        assertEquals("deleted", phone.send("POST", "/api/drinks", drink(id)).error())
    }

    @Test
    fun `clients may date a new row back but not into the future`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            val offline = clock.now() - 3 * 60 * 60_000L
            val created = phone.send("POST", "/api/drinks", drink(Ids.newId(), createdAt = offline)).body<DrinkDto>()
            assertEquals(offline, created.createdAt)
            assertEquals(clock.now(), created.updatedAt)

            val skewed = phone.send("POST", "/api/drinks", drink(Ids.newId(), createdAt = clock.now() + 60_000)).body<DrinkDto>()
            assertEquals(clock.now() + 60_000, skewed.createdAt)
            assertEquals("validation", phone.send("POST", "/api/drinks", drink(Ids.newId(), createdAt = clock.now() + 10 * 60_000)).error())
        }
    }

    @Test
    fun `a stale update merges field by field and reports fields changed on both sides`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            val id = Ids.newId()
            val base = phone.send("POST", "/api/drinks", drink(id, comment = "Wasser")).body<DrinkDto>()
            clock.advance()
            val onWeb = web.send("PUT", "/api/drinks/$id", drink(volume = 300, comment = "Wasser", baseRev = base.rev)).body<DrinkDto>()

            // The phone still has base.rev: it changes only the comment – both changes survive.
            clock.advance()
            val merged = phone.send("PUT", "/api/drinks/$id", drink(volume = 250, comment = "Leitungswasser", baseRev = base.rev))
            assertEquals(HttpStatusCode.OK, merged.status)
            assertNull(merged.headers["X-Mcas-Conflicts"])
            val after = merged.body<DrinkDto>()
            assertEquals(300, after.volumeMl)
            assertEquals("Leitungswasser", after.comment)
            assertTrue(after.rev > onWeb.rev)

            // Both change the volume: the newer edit wins, the field is reported.
            clock.advance()
            val webAgain = web.send("PUT", "/api/drinks/$id", drink(volume = 400, comment = "Leitungswasser", baseRev = after.rev)).body<DrinkDto>()
            clock.advance()
            val newer = phone.send("PUT", "/api/drinks/$id", drink(volume = 350, comment = "Leitungswasser", baseRev = after.rev))
            assertEquals("volumeMl", newer.headers["X-Mcas-Conflicts"])
            assertEquals(350, newer.body<DrinkDto>().volumeMl)

            // An edit made before the other side's change (queued offline) loses; the phone clock is an hour behind.
            clock.advance()
            val current = web.send("PUT", "/api/drinks/$id", drink(volume = 450, comment = "Leitungswasser", baseRev = newer.body<DrinkDto>().rev)).body<DrinkDto>()
            val older = phone.put("/api/drinks/$id") {
                contentType(ContentType.Application.Json)
                header("X-Mcas-Edited-At", webAgain.updatedAt - 3_600_000L)
                header("X-Mcas-Client-Time", clock.now() - 3_600_000L)
                setBody(buildJsonObject(drink(volume = 200, comment = "Leitungswasser", baseRev = after.rev)))
            }
            assertEquals("volumeMl", older.headers["X-Mcas-Conflicts"])
            assertEquals(450, older.body<DrinkDto>().volumeMl)
            assertEquals(current.rev, older.body<DrinkDto>().rev, "nothing changed, so no new rev")

            // The web app keeps its strict rule.
            assertEquals("stale", web.send("PUT", "/api/drinks/$id", drink(volume = 100, baseRev = base.rev)).error())
        }
    }

    @Test
    fun `id lists merge as sets, documents as a whole`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            val foods = listOf("Tomate", "Reis", "Käse").map { name -> phone.send("POST", "/api/foods") { put("name", name) }.body<FoodDto>().id }
            val mealId = Ids.newId()
            fun meal(ids: List<String>, baseRev: Long? = null): JsonObjectBuilder.() -> Unit = {
                put("id", mealId); put("date", day); put("timestamp", t0)
                putJsonArray("foodIds") { ids.forEach { add(it) } }
                baseRev?.let { put("baseRev", it) }
            }
            val meal = phone.send("POST", "/api/meals", meal(listOf(foods[0]))).body<MealDto>()
            clock.advance()
            web.send("PUT", "/api/meals/$mealId", meal(listOf(foods[0], foods[1]), meal.rev))
            clock.advance()
            val merged = phone.send("PUT", "/api/meals/$mealId", meal(listOf(foods[0], foods[2]), meal.rev)).body<MealDto>()
            assertEquals(foods.sorted(), merged.foodIds.sorted())

            val episodeId = Ids.newId()
            fun episode(suspects: List<String>, end: Long?, baseRev: Long? = null): JsonObjectBuilder.() -> Unit = {
                put("id", episodeId); put("date", day); put("startTime", t0); put("grade", 2)
                end?.let { put("endTime", it) }
                putJsonArray("suspectedFoodIds") { suspects.forEach { add(it) } }
                baseRev?.let { put("baseRev", it) }
            }
            val episode = phone.send("POST", "/api/episodes", episode(emptyList(), null)).body<EpisodeDto>()
            clock.advance()
            web.send("PUT", "/api/episodes/$episodeId", episode(listOf(foods[1]), null, episode.rev))
            clock.advance()
            val mergedEpisode = phone.send("PUT", "/api/episodes/$episodeId", episode(listOf(foods[0]), t0 + 3_600_000, episode.rev)).body<EpisodeDto>()
            assertEquals(listOf(foods[0], foods[1]).sorted(), mergedEpisode.suspectedFoodIds)
            assertEquals(t0 + 3_600_000, mergedEpisode.endTime)

            val testId = Ids.newId()
            fun standTest(minute: Int, heartRate: Int, baseRev: Long? = null): JsonObjectBuilder.() -> Unit = {
                put("id", testId); put("date", day); put("startTime", t0)
                put("protocol", "NASA_LEAN"); put("mode", "MANUAL"); put("status", "COMPLETED")
                putJsonArray("readings") { addJsonObject { put("phase", "STANDING"); put("minute", minute); put("heartRate", heartRate) } }
                baseRev?.let { put("baseRev", it) }
            }
            val test = phone.send("POST", "/api/stand-tests", standTest(1, 80)).body<StandTestDto>()
            clock.advance()
            web.send("PUT", "/api/stand-tests/$testId", standTest(2, 90, test.rev))
            clock.advance()
            val document = phone.send("PUT", "/api/stand-tests/$testId", standTest(3, 100, test.rev))
            assertEquals("readings", document.headers["X-Mcas-Conflicts"])
            assertEquals(listOf(3), document.body<StandTestDto>().readings.map { it.minute })
        }
    }

    @Test
    fun `a merge that breaks a rule between fields is rejected`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            val id = Ids.newId()
            fun episode(start: Long, end: Long, baseRev: Long? = null): JsonObjectBuilder.() -> Unit = {
                put("id", id); put("date", day); put("startTime", start); put("endTime", end); put("grade", 2)
                baseRev?.let { put("baseRev", it) }
            }
            val base = phone.send("POST", "/api/episodes", episode(t0, t0 + 2 * 3_600_000)).body<EpisodeDto>()
            clock.advance()
            web.send("PUT", "/api/episodes/$id", episode(t0 + 90 * 60_000, t0 + 2 * 3_600_000, base.rev))
            clock.advance()
            val broken = phone.send("PUT", "/api/episodes/$id", episode(t0, t0 + 60 * 60_000, base.rev))
            assertEquals(HttpStatusCode.BadRequest, broken.status)
            assertEquals("validation", broken.error())
        }
    }

    @Test
    fun `therapy phases and challenges never merge`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            val medication = phone.send("POST", "/api/medications") { put("name", "Cetirizin") }.body<MedicationDefDto>()
            fun phase(dose: Double, baseRev: Long? = null): JsonObjectBuilder.() -> Unit = {
                put("medicationDefId", medication.id); put("startDate", "2026-10-01"); put("dose", dose)
                baseRev?.let { put("baseRev", it) }
            }
            val phase = phone.send("POST", "/api/medication-schedules", phase(10.0)).body<ScheduleDto>()
            web.send("PUT", "/api/medication-schedules/${phase.id}", phase(5.0, phase.rev))
            assertEquals("stale", phone.send("PUT", "/api/medication-schedules/${phase.id}", phase(20.0, phase.rev)).error())
        }
    }

    @Test
    fun `deletes are idempotent, win over later changes and are final`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            val id = Ids.newId()
            val base = phone.send("POST", "/api/drinks", drink(id)).body<DrinkDto>()
            clock.advance()
            web.send("PUT", "/api/drinks/$id", drink(volume = 300, baseRev = base.rev))

            val deleted = phone.delete("/api/drinks/$id?baseRev=${base.rev}")
            assertEquals(HttpStatusCode.NoContent, deleted.status)
            assertEquals("deleted-after-change", deleted.headers["X-Mcas-Conflicts"])
            assertEquals(HttpStatusCode.NoContent, phone.delete("/api/drinks/$id?baseRev=${base.rev}").status)
            assertEquals("deleted", phone.send("PUT", "/api/drinks/$id", drink(volume = 500, baseRev = base.rev)).error())
            assertEquals(HttpStatusCode.NotFound, web.delete("/api/drinks/$id?baseRev=${base.rev}").status)
            assertEquals(HttpStatusCode.NotFound, phone.delete("/api/drinks/${Ids.newId()}?baseRev=1").status)
        }
    }

    @Test
    fun `unchanged writes in merge mode create no new rev`() = apiTest { web, _ ->
        val (phone, _) = device(web)
        val id = Ids.newId()
        val drink = phone.send("POST", "/api/drinks", drink(id, comment = "x")).body<DrinkDto>()
        assertEquals(drink.rev, phone.send("PUT", "/api/drinks/$id", drink(comment = "x", baseRev = drink.rev)).body<DrinkDto>().rev)

        val log = phone.send("PATCH", "/api/daily-logs/$day") { put("energyLevel", 1) }.body<DailyLogDto>()
        assertEquals(log.rev, phone.send("PATCH", "/api/daily-logs/$day") { put("energyLevel", 1) }.body<DailyLogDto>().rev)
        assertTrue(web.send("PATCH", "/api/daily-logs/$day") { put("energyLevel", 1) }.body<DailyLogDto>().rev > log.rev)
    }

    @Test
    fun `the profile merges field by field`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            fun profile(plan: String?, notes: String?, baseRev: Long): JsonObjectBuilder.() -> Unit = {
                for (field in listOf("name", "birthDate", "bloodType", "emergencyPlanAuthor", "emergencyPlanDate", "anesthesiaNotes")) put(field, null as String?)
                for (list in listOf("diagnoses", "intolerances", "emergencyMeds", "contacts", "doctors")) putJsonArray(list) {}
                put("emergencyPlan", plan)
                put("notes", notes)
                put("baseRev", baseRev)
            }
            val saved = phone.send("PUT", "/api/profile", profile("Adrenalin", null, 0)).body<ProfileDto>()
            clock.advance()
            web.send("PUT", "/api/profile", profile("Adrenalin", "Notiz vom Web", saved.rev))
            clock.advance()
            val merged = phone.send("PUT", "/api/profile", profile("Adrenalin, dann 112", null, saved.rev)).body<ProfileDto>()
            assertEquals("Adrenalin, dann 112", merged.emergencyPlan)
            assertEquals("Notiz vom Web", merged.notes)
        }
    }

    @Test
    fun `a phone that only knows the empty profile does not wipe lists entered on the web`() {
        val clock = TestClock()
        apiTest(clock) { web, _ ->
            val (phone, _) = device(web)
            fun profile(bloodType: String?, withLists: Boolean): JsonObjectBuilder.() -> Unit = {
                for (field in listOf("name", "birthDate", "emergencyPlan", "emergencyPlanAuthor", "emergencyPlanDate", "anesthesiaNotes", "notes")) put(field, null as String?)
                put("bloodType", bloodType)
                for (list in listOf("diagnoses", "contacts", "doctors")) putJsonArray(list) {}
                putJsonArray("intolerances") {
                    if (withLists) addJsonObject { put("substance", "Testsubstanz"); put("kind", "DRUG"); put("reaction", null as String?); put("severe", true) }
                }
                putJsonArray("emergencyMeds") {
                    if (withLists) addJsonObject { put("medicationDefId", null as String?); put("name", "Testmittel"); put("dose", null as String?); put("instructions", null as String?) }
                }
                put("baseRev", 0)
            }
            assertEquals(HttpStatusCode.OK, web.send("PUT", "/api/profile", profile(null, withLists = true)).status)
            clock.advance()
            val response = phone.send("PUT", "/api/profile", profile("A+", withLists = false))
            val merged = response.body<ProfileDto>()
            assertEquals("A+", merged.bloodType)
            assertEquals(listOf("Testsubstanz"), merged.intolerances.map { it.substance })
            assertEquals(listOf("Testmittel"), merged.emergencyMeds.map { it.name })
            assertNull(response.headers["X-Mcas-Conflicts"])
        }
    }

    @Test
    fun `uploads, lab reports and dose changes can be repeated`() = apiTest { web, services ->
        val (phone, _) = device(web)
        val png = tinyPng()
        val attachmentId = Ids.newId()
        suspend fun upload(bytes: ByteArray) = phone.post("/api/attachments?id=$attachmentId&fileName=haut.png&date=$day") {
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
        }
        val first = upload(png).body<AttachmentDto>()
        assertEquals(attachmentId, first.id)
        assertEquals(first.rev, upload(png).body<AttachmentDto>().rev)
        assertEquals("id_conflict", upload(png + byteArrayOf(0)).error())
        assertEquals(1, services.db.read { conn -> conn.query("SELECT 1 FROM attachments") { true } }.size)

        val tryptase = phone.get("/api/catalog").body<JsonObject>()["labTests"].toString().let { Regex("\"id\":\"([^\"]+)\",\"seedKey\":\"tryptase\"").find(it)!!.groupValues[1] }
        val resultIds = listOf(Ids.newId(), Ids.newId())
        val batch: JsonObjectBuilder.() -> Unit = {
            putJsonArray("results") {
                resultIds.forEachIndexed { i, id -> addJsonObject { put("id", id); put("labTestId", tryptase); put("date", day); put("value", 5.0 + i) } }
            }
        }
        val saved = phone.send("POST", "/api/lab-results/batch", batch).body<List<LabResultDto>>()
        assertEquals(resultIds, saved.map { it.id })
        assertEquals(saved.map { it.rev }, phone.send("POST", "/api/lab-results/batch", batch).body<List<LabResultDto>>().map { it.rev })

        val medication = phone.send("POST", "/api/medications") { put("name", "Famotidin") }.body<MedicationDefDto>()
        val phase = phone.send("POST", "/api/medication-schedules") { put("medicationDefId", medication.id); put("startDate", "2026-09-01"); put("dose", 20.0) }.body<ScheduleDto>()
        val newId = Ids.newId()
        val change: JsonObjectBuilder.() -> Unit = { put("date", "2026-10-01"); put("dose", 40.0); put("baseRev", phase.rev); put("newId", newId) }
        val next = phone.send("POST", "/api/medication-schedules/${phase.id}/change", change).body<ScheduleDto>()
        assertEquals(newId, next.id)
        assertEquals(next.rev, phone.send("POST", "/api/medication-schedules/${phase.id}/change", change).body<ScheduleDto>().rev)
        assertEquals(2, services.entries.schedules().size)
        // The same id for another change is not a repeat.
        val other: JsonObjectBuilder.() -> Unit = { put("date", "2026-10-01"); put("dose", 60.0); put("baseRev", phase.rev); put("newId", newId) }
        assertEquals("id_conflict", phone.send("POST", "/api/medication-schedules/${phase.id}/change", other).error())
        assertEquals(2, services.entries.schedules().size)
    }

    @Test
    fun `writes record the device as source`() = apiTest { web, services ->
        val (phone, deviceId) = device(web)
        val id = Ids.newId()
        phone.send("POST", "/api/drinks", drink(id))
        val (origin, updatedBy) = services.db.read { conn ->
            conn.query("SELECT origin, updatedBy FROM drink_entries WHERE id = ?", id) { it.getString(1) to it.getString(2) }.single()
        }
        assertEquals("device:$deviceId", origin)
        assertEquals("device:$deviceId", updatedBy)
        assertEquals(listOf("device:$deviceId"), services.db.read { conn -> conn.query("SELECT source FROM change_log WHERE rowId = ?", id) { it.getString(1) } })
    }

    @Test
    fun `a symptom tag counts as live with the client's creation time`() = apiTest { web, _ ->
        val (phone, _) = device(web)
        val flush = phone.get("/api/catalog").body<JsonObject>()["symptoms"].toString().let { Regex("\"id\":\"([^\"]+)\",\"seedKey\":\"flush\"").find(it)!!.groupValues[1] }
        val tag = phone.send("POST", "/api/tags") { put("name", "Flush"); put("category", "SYMPTOM"); put("symptomDefId", flush) }.body<TagDto>()
        val onset = 1_795_950_000_000L // 2026-11-29, within the overview's 90 days
        // logged offline one minute after the onset, uploaded much later: still a live (timed) reaction
        phone.send("POST", "/api/day-tags") { put("id", Ids.newId()); put("date", "2026-11-29"); put("tagId", tag.id); put("timestamp", onset); put("createdAt", onset + 60_000) }
        val overview = phone.get("/api/overview").body<OverviewDto>()
        assertEquals(listOf(onset), overview.recentReactions.map { it.start })
    }

    @Test
    fun `nights entered a day later are not shifted unless imported from the old app`() = apiTest { web, _ ->
        val (phone, _) = device(web)
        val wake = t0
        phone.send("POST", "/api/night-entries") { put("id", Ids.newId()); put("date", day); put("wakeTime", wake); put("createdAt", wake + 24 * 3_600_000L) }
        val timeline = phone.get("/api/timeline?from=${wake - 3_600_000}&to=${wake + 3_600_000}").body<TimelineDto>()
        assertEquals(listOf(wake), timeline.nightEntries.map { it.wakeTime })
        assertEquals(emptyList(), timeline.shiftedNightIds)
    }

    /** 1×1 transparent PNG. */
    private fun tinyPng(): ByteArray = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==",
    )
}
