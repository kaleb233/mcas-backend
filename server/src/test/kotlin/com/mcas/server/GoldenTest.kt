package com.mcas.server

import com.mcas.core.Ids
import com.mcas.core.store.string
import com.mcas.core.api.ContainerInput
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileMedicationDto
import com.mcas.core.api.Protocol
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TagInput
import com.mcas.core.api.VitalInput
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.toMap
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Everything the app does against the server, recorded once (phase 3d-2): a paired device and the web app write and
 * read through every endpoint the app uses – creates and their repeats, merges with and without conflicts, check-in,
 * catalogues with `in_use`, reaction suspects, deletes, the profile, days and the timeline – on a fixed clock with fixed
 * ids. The golden file holds each answer with its conflict header, then `change_log` and every stored row. Moving the
 * logic to `core` must leave it unchanged; after an intended change, UPDATE_GOLDEN=1 rewrites it.
 */
class GoldenTest {
    private val repoRoot: Path = Path.of(System.getProperty("mcas.repoRoot") ?: "..").toAbsolutePath().normalize()
    private val golden: Path = repoRoot.resolve("server/src/test/resources/golden/client-scenario.txt")
    private val zone = ZoneId.of("Europe/Berlin")

    /** 2026-11-20, 12:00 in Berlin: "now" of the scenario. */
    private val start = at("2026-11-20", 12, 0)

    private fun at(date: String, hour: Int, minute: Int) = LocalDate.parse(date).atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)

    @Test
    fun `the client scenario answers and stores exactly as recorded`() {
        val clock = TestClock(start)
        var recorded = ""
        apiTest(clock) { web, services ->
            val (device, deviceId) = pairDevice(web)
            val run = Scenario(clock, device, web)
            run.play()
            recorded = (run.text.toString() + dump(services)).replace(deviceId, "<device>")
        }
        if (System.getenv("UPDATE_GOLDEN") == "1") {
            Files.createDirectories(golden.parent)
            Files.writeString(golden, recorded)
        }
        val expected = if (Files.exists(golden)) Files.readString(golden) else ""
        assertEquals(expected, recorded, "the client scenario changed; if intended, rewrite it with UPDATE_GOLDEN=1")
    }

    private suspend fun ApplicationTestBuilder.pairDevice(web: HttpClient): Pair<HttpClient, String> {
        val anonymous = createClient {
            install(ContentNegotiation) { json(AppJson) }
            defaultRequest { header(Protocol.CSRF_HEADER, Protocol.CSRF_VALUE) }
        }
        val code = web.post("/api/devices/pairing").body<PairingCodeDto>().code
        val paired = anonymous.post("/api/devices/pair") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("code", code); put("deviceName", "Golden phone") })
        }.body<PairResultDto>()
        val device = createClient {
            defaultRequest {
                header(Protocol.CSRF_HEADER, Protocol.CSRF_VALUE)
                header(HttpHeaders.Authorization, "Bearer ${paired.token}")
            }
        }
        return device to paired.deviceId
    }

    /** The calls in order; each one a second after the previous on the scenario clock. */
    private inner class Scenario(private val clock: TestClock, private val device: HttpClient, private val web: HttpClient) {
        val text = StringBuilder()
        private var step = 0

        private val glass = id(1)
        private val parmesan = id(2)
        private val rice = id(3)
        private val tomato = id(4)
        private val stress = id(5)
        private val flushTag = id(6)
        private val walk = id(7)
        private val cetirizine = id(8)
        private val pen = id(9)
        private val breakfast = id(10)
        private val dinner = id(11)
        private val water = id(12)
        private val tea = id(13)
        private val intake = id(14)
        private val flush = id(15)
        private val hives = id(16)
        private val reaction = id(17)
        private val stressDay = id(18)
        private val flushNow = id(19)
        private val night = id(20)
        private val pulse = id(21)
        private val phase = id(22)

        private val today = "2026-11-20"
        private val yesterday = "2026-11-19"

        suspend fun play() {
            get("device", "/api/catalog")
            get("device", "/api/profile")

            // Catalogues, created on the phone with its own ids.
            post("device", "/api/containers", ContainerInput.serializer(), ContainerInput("Glas", 250, id = glass, createdAt = clock.now()))
            post("device", "/api/foods", FoodInput.serializer(), FoodInput("Parmesan", "DAIRY", isHistamineRich = true, id = parmesan, createdAt = clock.now()))
            post("device", "/api/foods", FoodInput.serializer(), FoodInput("Reis", "GRAIN", id = rice, createdAt = clock.now()))
            post("device", "/api/tags", TagInput.serializer(), TagInput("Stress", "TRIGGER", id = stress, createdAt = clock.now()))
            post("device", "/api/tags", TagInput.serializer(), TagInput("Flush", "SYMPTOM", symptomDefId = Ids.symptomId("flush"), id = flushTag, createdAt = clock.now()))
            post("device", "/api/tags", TagInput.serializer(), TagInput("Spaziergang", "ACTIVITY", id = walk, createdAt = clock.now()))
            post(
                "device", "/api/medications", MedicationDefInput.serializer(),
                MedicationDefInput("Cetirizin", "mg", 10.0, kind = "H1", id = cetirizine, createdAt = clock.now()),
            )
            post(
                "device", "/api/medications", MedicationDefInput.serializer(),
                MedicationDefInput("Adrenalin", "mg", 0.3, kind = "EMERGENCY", asNeeded = true, brand = "Pen", id = pen, createdAt = clock.now()),
            )

            // Journal entries of two days.
            val meal = MealInput(today, at(today, 8, 0), "SMALL", "FRESH", "Frühstück", listOf(rice, parmesan), id = breakfast, createdAt = at(today, 8, 5))
            post("device", "/api/meals", MealInput.serializer(), meal)
            post("device", "/api/meals", MealInput.serializer(), meal) // a lost answer, sent again: the same row
            post("device", "/api/meals", MealInput.serializer(), meal.copy(comment = "anders")) // the same id, other data
            post("device", "/api/meals", MealInput.serializer(), MealInput(yesterday, at(yesterday, 19, 0), foodIds = listOf(rice), id = dinner, createdAt = at(yesterday, 19, 10)))
            post("device", "/api/drinks", DrinkInput.serializer(), DrinkInput(today, at(today, 8, 10), glass, 250, comment = "Wasser", id = water, createdAt = at(today, 8, 10)))
            post("device", "/api/drinks", DrinkInput.serializer(), DrinkInput(today, at(today, 9, 30), null, 200, comment = "Tee", id = tea, createdAt = at(today, 9, 31)))
            post(
                "device", "/api/medication-entries", MedicationEntryInput.serializer(),
                MedicationEntryInput(today, at(today, 9, 0), cetirizine, 10.0, id = intake, createdAt = at(today, 9, 1)),
            )
            post(
                "device", "/api/symptom-entries", SymptomEntryInput.serializer(),
                SymptomEntryInput(today, at(today, 10, 30), symptomDefId = Ids.symptomId("flush"), severity = 2, durationMin = 45, id = flush, createdAt = at(today, 10, 40)),
            )
            post(
                "device", "/api/symptom-entries", SymptomEntryInput.serializer(),
                SymptomEntryInput(today, at(today, 10, 45), symptomDefId = Ids.symptomId("throat_tightness"), severity = 3, id = hives, createdAt = at(today, 10, 50)),
            )
            post(
                "device", "/api/episodes", EpisodeInput.serializer(),
                EpisodeInput(today, at(today, 10, 20), at(today, 11, 30), 2, listOf(parmesan), id = reaction, createdAt = at(today, 11, 35)),
            )
            post("device", "/api/day-tags", DayTagInput.serializer(), DayTagInput(today, stress, id = stressDay, createdAt = at(today, 7, 0)))
            // Logged live: counts as a reaction event.
            post("device", "/api/day-tags", DayTagInput.serializer(), DayTagInput(today, flushTag, clock.now(), id = flushNow, createdAt = clock.now()))
            post("device", "/api/night-entries", NightEntryInput.serializer(), NightEntryInput(today, at(today, 3, 10), 150, id = night, createdAt = at(today, 7, 30)))
            post(
                "device", "/api/vitals", VitalInput.serializer(),
                VitalInput(today, at(today, 11, 0), "SITTING", heartRate = 96, systolic = 112, diastolic = 70, spo2 = 97, id = pulse, createdAt = at(today, 11, 1)),
            )

            // Check-in: single fields, null clears one.
            patch("device", "/api/daily-logs/$today", buildJsonObject {
                put(Protocol.DailyLogFields.ENERGY_LEVEL, 3)
                put(Protocol.DailyLogFields.SYMPTOM_FREE, false)
                put(Protocol.DailyLogFields.COMMENT, "unruhige Nacht")
            })
            patch("device", "/api/daily-logs/$today", buildJsonObject {
                put(Protocol.DailyLogFields.COMMENT, JsonNull)
                put(Protocol.DailyLogFields.FIRST_DRINK_TIME, at(today, 8, 10))
            })

            // Edits on both sides: different fields merge, the same field is a conflict the newer edit wins.
            val drink = DrinkInput(today, at(today, 8, 10), glass, 250, comment = "Wasser")
            val base = rev("drink_entries", water)
            put("web", "/api/drinks/$water", DrinkInput.serializer(), drink.copy(volumeMl = 300, baseRev = base))
            put("device", "/api/drinks/$water", DrinkInput.serializer(), drink.copy(comment = "Leitungswasser", baseRev = base), editedAt = clock.now() - 500)
            val merged = rev("drink_entries", water)
            put("web", "/api/drinks/$water", DrinkInput.serializer(), drink.copy(volumeMl = 400, comment = "Leitungswasser", baseRev = merged))
            put("device", "/api/drinks/$water", DrinkInput.serializer(), drink.copy(volumeMl = 350, comment = "Leitungswasser", baseRev = merged), editedAt = clock.now() + 200)
            // The web app never merges: a stale base is refused.
            put("web", "/api/drinks/$water", DrinkInput.serializer(), drink.copy(volumeMl = 500, baseRev = merged))

            // Suspects of a reaction, edited on both sides.
            val episode = EpisodeInput(today, at(today, 10, 20), at(today, 11, 30), 2, listOf(parmesan))
            val episodeBase = rev("episodes", reaction)
            put("web", "/api/episodes/$reaction", EpisodeInput.serializer(), episode.copy(suspectedFoodIds = listOf(parmesan, rice), baseRev = episodeBase))
            put(
                "device", "/api/episodes/$reaction", EpisodeInput.serializer(),
                episode.copy(suspectedTagIds = listOf(stress), comment = "nach dem Frühstück", baseRev = episodeBase),
            )

            // Catalogue rules: in use → refused, archive instead; unused → deleted, a repeat changes nothing.
            delete("device", "/api/foods/$parmesan", rev("food_items", parmesan))
            put(
                "device", "/api/foods/$parmesan", FoodInput.serializer(),
                FoodInput("Parmesan", "DAIRY", isHistamineRich = true, isActive = false, baseRev = rev("food_items", parmesan)),
            )
            val walkRev = rev("tags", walk)
            delete("device", "/api/tags/$walk", walkRev)
            delete("device", "/api/tags/$walk", walkRev)
            post("device", "/api/foods", FoodInput.serializer(), FoodInput("Tomate", "VEGETABLE", id = tomato, createdAt = clock.now()))
            delete("device", "/api/foods/$tomato", rev("food_items", tomato))
            post("device", "/api/foods", FoodInput.serializer(), FoodInput("Tomate", "VEGETABLE", id = tomato, createdAt = clock.now()))

            // A delete wins over a newer change and says so.
            val teaBase = rev("drink_entries", tea)
            put("web", "/api/drinks/$tea", DrinkInput.serializer(), DrinkInput(today, at(today, 9, 30), null, 300, comment = "Tee", baseRev = teaBase))
            delete("device", "/api/drinks/$tea", teaBase)
            delete("device", "/api/drinks/$tea", teaBase)

            // The profile: created on base 0, merged with the web, a conflict on the same field.
            val profile = ProfileInput(
                name = "Alex Example", birthDate = "1990-03-12", bloodType = null,
                diagnoses = listOf(ProfileDiagnosisDto("Mastzellaktivierungssyndrom", "SUSPECTED", "2025")),
                intolerances = emptyList(),
                emergencyMeds = listOf(ProfileMedicationDto(pen, "Adrenalin (Pen)", null, null)),
                contacts = listOf(ProfileContactDto("Sam Example", "Partner", "+49 30 0000000")),
                doctors = emptyList(), emergencyPlan = null, emergencyPlanAuthor = null, emergencyPlanDate = null,
                anesthesiaNotes = null, notes = null, baseRev = 0,
            )
            put("device", "/api/profile", ProfileInput.serializer(), profile, editedAt = clock.now())
            val first = rev("profile", Ids.PROFILE_ID)
            put("web", "/api/profile", ProfileInput.serializer(), profile.copy(notes = "Latexfreie Handschuhe", baseRev = first))
            put("device", "/api/profile", ProfileInput.serializer(), profile.copy(bloodType = "A+", baseRev = first), editedAt = clock.now())
            val second = rev("profile", Ids.PROFILE_ID)
            put("web", "/api/profile", ProfileInput.serializer(), profile.copy(bloodType = "A+", notes = "vom Web", baseRev = second))
            put("device", "/api/profile", ProfileInput.serializer(), profile.copy(bloodType = "A+", notes = "vom Handy", baseRev = second), editedAt = clock.now() + 100)

            // A therapy phase from the web, read by the card.
            post(
                "web", "/api/medication-schedules", ScheduleInput.serializer(),
                ScheduleInput(cetirizine, "2026-11-01", dose = 10.0, timesPerDay = 1, id = phase, createdAt = clock.now()),
            )
            get("device", "/api/medication-schedules")

            // What the app reads.
            get("device", "/api/days?from=2026-11-18&to=$today")
            get("device", "/api/days/$today")
            get("device", "/api/days/$yesterday")
            get("device", "/api/timeline?from=${at(yesterday, 0, 0)}&to=${at(today, 23, 59)}")
            get("device", "/api/episodes?from=2026-11-01&to=$today")
            get("device", "/api/profile")
            get("device", "/api/catalog")
        }

        /** The rev of a row as stored now (what a client last saw). */
        private fun rev(table: String, rowId: String): Long = revs[table to rowId] ?: error("no rev for $table/$rowId")

        private val revs = HashMap<Pair<String, String>, Long>()

        private suspend fun get(who: String, path: String) = send(who, HttpMethod.Get, path, null)

        private suspend fun <T> post(who: String, path: String, serializer: KSerializer<T>, body: T) =
            send(who, HttpMethod.Post, path, AppJson.encodeToString(serializer, body))

        private suspend fun <T> put(who: String, path: String, serializer: KSerializer<T>, body: T, editedAt: Long? = null) =
            send(who, HttpMethod.Put, path, AppJson.encodeToString(serializer, body), editedAt)

        private suspend fun patch(who: String, path: String, body: JsonObject) = send(who, HttpMethod.Patch, path, body.toString(), clock.now())

        private suspend fun delete(who: String, path: String, baseRev: Long) =
            send(who, HttpMethod.Delete, "$path?baseRev=$baseRev", null, clock.now())

        private suspend fun send(who: String, method: HttpMethod, path: String, body: String?, editedAt: Long? = null) {
            clock.advance(1_000)
            val client = if (who == "device") device else web
            val response = client.request(path) {
                this.method = method
                // As the app does: changes from a device merge field by field, dated to the edit on the phone.
                if (who == "device" && method != HttpMethod.Get && method != HttpMethod.Post) {
                    header(Protocol.MERGE_HEADER, Protocol.MERGE_FIELDS)
                    header(Protocol.EDITED_AT_HEADER, (editedAt ?: clock.now()).toString())
                    header(Protocol.CLIENT_TIME_HEADER, clock.now().toString())
                }
                if (body != null) setBody(TextContent(body, ContentType.Application.Json))
            }
            step++
            text.append("### %02d %s %s %s\n".format(step, who, method.value, path))
            if (body != null) text.append("> ").append(body).append('\n')
            text.append("< ").append(response.status.value)
            response.headers[Protocol.CONFLICTS_HEADER]?.let { text.append(" conflicts: ").append(it) }
            text.append('\n')
            val answer = response.bodyAsText()
            if (answer.isNotEmpty()) {
                val json = Json.parseToJsonElement(answer)
                text.append(render(json)).append('\n')
                remember(json)
            }
            text.append('\n')
        }

        /** Notes the rev of every row in an answer, so later calls send the base a client would have. */
        private fun remember(json: JsonElement) {
            when (json) {
                is JsonArray -> json.forEach(::remember)
                is JsonObject -> {
                    val rowId = (json["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    val rev = (json["rev"] as? JsonPrimitive)?.content?.toLongOrNull()
                    if (rev != null) {
                        val table = tableOf(json)
                        if (table != null) revs[table to (rowId ?: Ids.PROFILE_ID)] = rev
                    }
                    json.values.forEach(::remember)
                }
                else -> Unit
            }
        }

        /** Which table an answer object belongs to, told apart by its fields. */
        private fun tableOf(json: JsonObject): String? = when {
            "bloodType" in json -> "profile"
            "volumeMl" in json && "date" in json -> "drink_entries"
            "volumeMl" in json -> "containers"
            "foodIds" in json -> "meal_entries"
            "suspectedFoodIds" in json -> "episodes"
            "isLiberator" in json -> "food_items"
            "symptomDefId" in json && "category" in json -> "tags"
            "tagId" in json -> "day_tags"
            else -> null
        }
    }

    /** change_log in order, then every stored row of the registered tables and the meal foods, ordered by id. */
    private fun dump(services: Services): String = services.db.read { conn ->
        val out = StringBuilder("### change_log\n")
        conn.query("SELECT rev, tbl, rowId, op, source, at, snapshot FROM change_log ORDER BY rev") { rs ->
            buildJsonObject {
                put("rev", rs.getLong(1))
                put("tbl", rs.getString(2))
                put("rowId", rs.getString(3))
                put("op", rs.getString(4))
                put("source", rs.getString(5))
                put("at", rs.getLong(6))
                put("snapshot", Json.parseToJsonElement(rs.string(7)))
            }
        }.forEach { out.append(it.toString()).append('\n') }
        for (spec in Tables.all.sortedBy { it.name }) {
            out.append("\n### ").append(spec.name).append('\n')
            conn.query("SELECT * FROM ${spec.name} ORDER BY id") { rs -> row(rs.toMap()) }.forEach { out.append(it.toString()).append('\n') }
        }
        out.append("\n### ").append(Tables.MEAL_FOODS).append('\n')
        conn.query("SELECT * FROM ${Tables.MEAL_FOODS} ORDER BY mealEntryId, foodItemId") { rs -> row(rs.toMap()) }
            .forEach { out.append(it.toString()).append('\n') }
        out.toString()
    }

    private fun row(values: Map<String, Any?>): JsonObject = buildJsonObject {
        for ((column, value) in values) {
            when (value) {
                null -> put(column, JsonNull)
                is Long -> put(column, value)
                is Double -> put(column, value)
                is Number -> put(column, value.toLong())
                else -> put(column, value.toString())
            }
        }
    }

    /** Readable and compact: objects and arrays of plain values on one line, everything else indented. */
    private fun render(element: JsonElement, indent: String = ""): String = when {
        element is JsonObject && element.isEmpty() -> "{}"
        element is JsonArray && element.isEmpty() -> "[]"
        flat(element) -> element.toString()
        element is JsonObject -> element.entries.joinToString(",\n", "{\n", "\n$indent}") { (key, value) ->
            "$indent  ${JsonPrimitive(key)}: ${render(value, "$indent  ")}"
        }
        element is JsonArray -> element.joinToString(",\n", "[\n", "\n$indent]") { "$indent  ${render(it, "$indent  ")}" }
        else -> element.toString()
    }

    private fun flat(element: JsonElement): Boolean = when (element) {
        is JsonObject -> element.values.all { it is JsonPrimitive || it is JsonArray && it.all { item -> item is JsonPrimitive } }
        is JsonArray -> element.all { it is JsonPrimitive }
        else -> true
    }
}
