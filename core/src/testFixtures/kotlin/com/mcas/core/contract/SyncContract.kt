package com.mcas.core.contract

import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.api.ApiException
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.SyncPageDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.SyncPushResultDto
import com.mcas.core.api.SyncResultDto
import com.mcas.core.api.SyncWriteDto
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.service.Challenges
import com.mcas.core.store.Migrations
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.exec
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncService
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncSide.PHONE
import com.mcas.core.sync.SyncSide.SERVER
import com.mcas.core.sync.run
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One case of [SyncContract]. [check] gets [SyncContract.DATABASES] databases on the latest schema; it empties them. */
class SyncCase internal constructor(val name: String, val check: (List<SqlDatabase>) -> Unit) {
    override fun toString(): String = name
}

/**
 * What the sync promises (ADR 0022), with both halves of core on real databases: the cases of the plan one by one,
 * and [histories], random sequences of everything that can happen. The server runs both with JDBC, the phone with its
 * bundled SQLite.
 */
object SyncContract {
    /** The server's database and those of up to three phones. */
    const val DATABASES = 4

    private fun case(name: String, phones: Int = 1, skew: Long = 0, zone: ZoneId = SYNC_ZONE, check: SyncWorld.() -> Unit) =
        SyncCase(name) { databases -> SyncWorld(databases, phones, zone) { skew }.check() }

    val cases: List<SyncCase> = listOf(
        case("what only one side changed reaches the other") { oneSided() },
        case("every field of every kind of row travels both ways") { allFields() },
        case("changes of both sides to a list add up") { lists() },
        case("the same field changed on both sides is asked") { sameField() },
        case("fields that belong together are asked together") { together() },
        case("a row with an open question waits, everything else goes on") { waitingRow() },
        case("deleted on the server and changed on the phone is asked") { deletedOnServer() },
        case("deleted on the phone and changed on the server is asked") { deletedOnPhone() },
        case("a deletion that meets no change is no question") { plainDeletions() },
        case("deleting a row with an open question asks about the deletion") { deletedWhileOpen() },
        case("the entries of a reaction keep their link while its deletion is a question") { reactionLinks() },
        case("an entry the server still uses is archived or kept") { inUse() },
        case("an entry deleted on the phone that the server starts to use is asked") { inUseByNews() },
        case("an entry deleted on the server but used on the phone comes back archived") { comesBackArchived() },
        case("an entry stays deleted when only an older version of a row used it") { staysDeleted() },
        case("entries of the same name become one") { sameName() },
        case("entries of the same name that are different things stay apart") { differentThings() },
        case("entries go out before the rows that use them, deletions after") { order() },
        case("a lost message leaves no duplicate and no question") { lostMessages() },
        case("a change after a lost answer is never undone silently") { afterLostAnswer() },
        case("a change taken back while it is still under way") { takenBack() },
        case("an earlier change arrives while a later one is sent") { overtaken() },
        case("the web makes the very change that the phone took back") { sameChange() },
        case("an answer is about the phone's change, whatever happened since") { answerInTime() },
        case("a form open while the server's change arrives") { openForm() },
        case("a form open while the server deletes the row") { openFormDeleted() },
        case("the first contact of two filled databases") { firstContact() },
        case("a restored server gets back what it lost") { restored() },
        case("a database file put back from outside is noticed") { rolledBack() },
        case("what the person has brought back on the phone does not go again without a word") { putBack() },
        case("a new version of the app loads everything once more") { newVersion() },
        case("the version of the app before this one noted more than it kept") { olderNotes() },
        case("a newer server says more than this version of the app can keep") { newerServer() },
        case("the clock of the phone decides nothing", skew = 26 * 3_600_000L) { wrongClock() },
        case("two phones and the web", phones = 2) { twoPhones() },
        case("what the server refuses is shown and can be put right") { refused() },
        case("a built-in symptom the server does not know yet") { unknownSeed() },
        case("every page can be stored on its own") { pages() },
        case("an interrupted load goes on where it stopped") { interrupted() },
        case("the regular medication is planned on both sides") { schedules() },
        case("phases that make room for each other go through in one sync") { makingRoom() },
        case("two plans for the same days: one has to give way") { overlapping() },
        case("a planned intake that went differently is one row everywhere") { intakes() },
        case("what was noted about intakes moves along when medications become one") { movedNotes() },
        case("a usual meal entered on both sides is one entry") { usualMeals() },
        case("a trial takes its plan along, whoever starts or ends it") { trials() },
        case("what one side knows to be severe holds back what the other has planned") { severe() },
        case("held back by one side, a trial stays so until the person plans it anew") { heldBack() },
        case("a trial planned anew begins, whatever the other side made of the old plan") { plannedAnew() },
        case("what the person says a doctor knows goes with the thing it is about") { doctorsWord() },
        case("a phone hears how food challenges went, and a doctor's word is about what it showed") { toldOnThePhone() },
        case("a doctor's word from a phone whose clock is behind", skew = -3 * 3_600_000L) { slowClock() },
        case("a trial held back does not begin because the two sides changed different things about it") { changedOnBothSides() },
        case("far from home, a phone comes to the same reasons as its server", zone = ZoneId.of("Asia/Tokyo")) { farFromHome() },
        case("far from home the other way", zone = ZoneId.of("America/New_York")) { farFromHome() },
        case("what is tried on both sides is asked, the days left out add up") { triedOnBothSides() },
        case("what was noted about intakes goes with the phase") { deletedPhase() },
        case("a phase that was set up again keeps its notes") { replacedPhase() },
        case("notes stay or go with their medication and are never asked alone") { notesOfAMedication() },
        case("rows keep who created them") { origins() },
        case("many questions are answered at once") { answerAll() },
        case("the server takes only what fits") { strictServer() },
    )

    /** Every kind of history; each finds other mistakes. */
    val histories: List<SyncHistory> = listOf(
        SyncHistory("one phone"),
        SyncHistory("one phone, no message lost", loss = 0.0),
        SyncHistory("three phones", phones = 3),
        SyncHistory("two phones that make entries of the same name", phones = 2, sameNames = true, ownData = true),
        SyncHistory("a server restored from a backup", phones = 2, restore = true),
        SyncHistory("a phone and a server that both have data", ownData = true, loss = 0.1),
        SyncHistory("a bad connection and always the same rows", phones = 2, loss = 0.5, fewRows = true),
        SyncHistory("a phone that is far from home", zone = ZoneId.of("Asia/Tokyo")),
    )

    /** Plays [runs] random histories, the first with [seed]; the same seed gives the same history. */
    fun play(databases: List<SqlDatabase>, history: SyncHistory, seed: Long, runs: Int): SyncHistoryResult {
        var questions = 0
        var unneeded = 0
        var joined = 0
        val failures = ArrayList<String>()
        for (n in seed until seed + runs) {
            val run = SyncHistoryRun(databases, history, n)
            try {
                run.play()
            } catch (e: Throwable) {
                val trace = if (e is IllegalStateException || e is AssertionError) "" else e.stackTrace.take(12).joinToString("\n    at ", "\n    at ")
                failures += "${history.name}, seed $n: ${e.message ?: e}$trace${run.story(e.message.orEmpty())}"
            }
            questions += run.questions
            unneeded += run.unneeded
            joined += run.joined
        }
        return SyncHistoryResult(runs, questions, unneeded, joined, failures)
    }

    // ---- Changes -------------------------------------------------------------------------

    private fun SyncWorld.oneSided() {
        val rice = server.create(Tables.foodItems, "name" to "Reis")
        val water = server.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.sync()
        assertEquals("Reis", phone.value(Tables.foodItems, rice, "name"))
        assertInStep()

        val meal = phone.create(Tables.mealEntries, "foodIds" to listOf(rice), "comment" to "Mittag")
        phone.sync()
        assertEquals(listOf(rice), server.value(Tables.mealEntries, meal, "foodIds"))
        assertEquals("device:phone-1", server.stored(Tables.mealEntries, meal)!!.updatedBy)
        assertInStep()

        // Each side changes something else, partly in the same row.
        server.edit(Tables.drinkEntries, water, "volumeMl" to 300)
        phone.edit(Tables.drinkEntries, water, "comment" to "Tee")
        phone.edit(Tables.mealEntries, meal, "size" to "SMALL")
        phone.sync()
        assertEquals(300L, phone.value(Tables.drinkEntries, water, "volumeMl"))
        assertEquals("Tee", server.value(Tables.drinkEntries, water, "comment"))
        assertEquals("SMALL", server.value(Tables.mealEntries, meal, "size"))
        assertInStep()

        // A field emptied on one side is a change like any other.
        phone.edit(Tables.mealEntries, meal, "comment" to null)
        server.edit(Tables.drinkEntries, water, "comment" to null)
        phone.sync()
        assertNull(server.value(Tables.mealEntries, meal, "comment"))
        assertNull(phone.value(Tables.drinkEntries, water, "comment"))
        assertInStep()

        // Changed and changed back: nothing to send.
        phone.edit(Tables.drinkEntries, water, "volumeMl" to 400)
        phone.edit(Tables.drinkEntries, water, "volumeMl" to 300)
        val rev = server.stored(Tables.drinkEntries, water)!!.rev
        phone.sync()
        assertEquals(rev, server.stored(Tables.drinkEntries, water)!!.rev)
        assertInStep()
    }

    private fun SyncWorld.allFields() {
        val symptom = server.create(Tables.symptomDefs)
        val container = server.create(Tables.containers)
        val food = server.create(Tables.foodItems)
        val other = server.create(Tables.foodItems, "name" to "Birne")
        val tag = server.create(Tables.tags)
        val medication = server.create(Tables.medicationDefs)
        phone.sync()
        fun documents(name: String) = arrayOf<Pair<String, Any?>>(
            "diagnoses" to JsonArray(listOf(buildJsonObject { put("text", "MCAS $name"); put("status", "CONFIRMED"); put("since", "2020") })),
            "intolerances" to JsonArray(listOf(buildJsonObject { put("substance", "Metamizol $name"); put("kind", "DRUG"); put("reaction", "Flush"); put("severe", true) })),
            "emergencyMeds" to JsonArray(listOf(buildJsonObject { put("medicationDefId", medication); put("name", "Pen $name"); put("dose", "0,3 mg"); put("instructions", "Oberschenkel") })),
            "contacts" to JsonArray(listOf(buildJsonObject { put("name", "Alex $name"); put("relation", "Familie"); put("phone", "0123") })),
            "doctors" to JsonArray(listOf(buildJsonObject { put("name", "Praxis $name"); put("specialty", "Allergologie"); put("phone", "0456"); put("address", "Ort") })),
        )
        fun clock(vararg times: String) = JsonArray(times.map(::JsonPrimitive))
        val first = mapOf(
            Tables.containers to arrayOf("name" to "Becher", "volumeMl" to 300, "sortOrder" to 2, "isActive" to false),
            Tables.foodItems to arrayOf(
                "name" to "Lachs", "category" to "FISH", "isProteinRich" to true, "isHistamineRich" to true, "isActive" to false,
                "histamineLevel" to 2, "isLiberator" to true, "isDaoBlocker" to true, "tolerance" to "AVOID", "notes" to "frisch",
            ),
            Tables.symptomDefs to arrayOf("name" to "Schwindel", "organSystem" to "CARDIO", "sortOrder" to 3, "isActive" to false),
            Tables.tags to arrayOf(
                "name" to "Hitze", "category" to "SYMPTOM", "color" to "#ff0000", "sortOrder" to 4, "isActive" to false, "symptomDefId" to symptom,
            ),
            Tables.medicationDefs to arrayOf(
                "name" to "Famotidin", "unit" to "Stück", "defaultDose" to 1.5, "sortOrder" to 5, "isActive" to false, "kind" to "H2",
                "asNeeded" to true, "brand" to "Marke", "excipients" to "Laktose",
            ),
            Tables.dailyLogs to arrayOf(
                "date" to "2026-11-20", "weightMorningKg" to 61.5, "weightEveningKg" to 62.0, "energyLevel" to -2, "sleepStartTime" to 1_795_000_000_000L,
                "firstDrinkTime" to 1_795_030_000_000L, "urinVolumeMl" to 1500, "urinSG" to 1.01, "comment" to "ruhig", "symptomFree" to false,
                "thirst" to 1, "nightRating" to -1, "complaints" to 0,
            ),
            Tables.usualMeals to arrayOf("name" to "Frühstück", "time" to "08:00", "foodIds" to listOf(food), "size" to "SMALL", "preparation" to "FRESH"),
            Tables.drinkEntries to arrayOf("containerId" to container, "volumeMl" to 330, "isNight" to true, "comment" to "Wasser"),
            Tables.mealEntries to arrayOf("size" to "SNACK", "preparation" to "FRESH", "comment" to "Snack", "foodIds" to listOf(food)),
            Tables.dayTags to arrayOf("tagId" to tag, "timestamp" to now, "comment" to "Termin"),
            Tables.medicationEntries to arrayOf("medicationDefId" to medication, "dose" to 10.0, "comment" to "morgens"),
            Tables.nightEntries to arrayOf("drinkVolumeMl" to 100, "comment" to "Durst"),
            Tables.episodes to arrayOf(
                "endTime" to now + 3_600_000, "grade" to 3, "suspectedFoodIds" to listOf(food), "suspectedTagIds" to listOf(tag), "comment" to "abends",
            ),
            Tables.symptomEntries to arrayOf("timeApprox" to true, "symptomDefId" to symptom, "severity" to 3, "durationMin" to 45, "comment" to "Hände"),
            Tables.medicationSchedules to arrayOf(
                "medicationDefId" to medication, "startDate" to "2026-11-01", "endDate" to "2026-11-20", "dose" to 10.0, "timesPerDay" to 2, "rampUpDays" to 7,
                "comment" to "Phase", "times" to clock("08:00", "22:00"), "everyDays" to 2, "countsFrom" to 1_793_600_000_000L,
                "countsUntil" to 1_795_200_000_000L, "paused" to true,
            ),
            Tables.intakeExceptions to arrayOf("medicationDefId" to medication, "date" to "2026-11-05", "time" to "08:00", "taken" to true, "dose" to 5.0),
            Tables.trials to arrayOf<Pair<String, Any?>>(
                "kind" to "FOOD", "title" to null, "foodItemId" to food, "startDate" to "2026-11-02", "endDate" to "2026-11-06", "amount" to "1 Portion", "time" to "08:00",
                "skippedDates" to listOf("2026-11-03", "2026-11-04"), "verdict" to "TOLERATED", "comment" to "mit Milch",
            ),
            Tables.vitalEntries to arrayOf("position" to "SUPINE", "heartRate" to 66, "systolic" to 118, "diastolic" to 76, "spo2" to 98, "comment" to "liegend"),
            Tables.profile to arrayOf<Pair<String, Any?>>(
                "name" to "Erika Muster", "birthDate" to "1990-05-01", "bloodType" to "0+", *documents("1"), "emergencyPlan" to "Plan",
                "emergencyPlanAuthor" to "Praxis", "emergencyPlanDate" to "2026-01-01", "anesthesiaNotes" to "Narkose", "notes" to "Notiz",
            ),
        )
        val second = mapOf(
            Tables.containers to arrayOf("name" to "Tasse", "volumeMl" to 200, "sortOrder" to 7, "isActive" to true),
            Tables.foodItems to arrayOf(
                "name" to "Reis", "category" to "GRAIN", "isProteinRich" to false, "isHistamineRich" to false, "isActive" to true,
                "histamineLevel" to null, "isLiberator" to false, "isDaoBlocker" to false, "tolerance" to "SAFE", "notes" to null,
            ),
            Tables.symptomDefs to arrayOf("name" to "Husten", "organSystem" to "RESPIRATORY", "sortOrder" to 8, "isActive" to true),
            Tables.tags to arrayOf("name" to "Kälte", "category" to "ENVIRONMENT", "color" to null, "sortOrder" to 9, "isActive" to true, "symptomDefId" to null),
            Tables.medicationDefs to arrayOf(
                "name" to "Cromo", "unit" to "ml", "defaultDose" to null, "sortOrder" to 1, "isActive" to true, "kind" to null,
                "asNeeded" to false, "brand" to null, "excipients" to null,
            ),
            Tables.dailyLogs to arrayOf(
                "weightMorningKg" to 60.0, "weightEveningKg" to null, "energyLevel" to 1, "sleepStartTime" to null,
                "firstDrinkTime" to null, "urinVolumeMl" to null, "urinSG" to null, "comment" to null, "symptomFree" to true,
                "thirst" to null, "nightRating" to 1, "complaints" to -1,
            ),
            Tables.usualMeals to arrayOf("name" to "Brotzeit", "time" to "18:30", "foodIds" to listOf(other), "size" to "LARGE", "preparation" to null),
            Tables.drinkEntries to arrayOf(
                "date" to "2026-11-21", "timestamp" to 1_795_300_000_000L, "containerId" to null, "volumeMl" to 100, "isNight" to false, "comment" to null,
            ),
            Tables.mealEntries to arrayOf(
                "date" to "2026-11-21", "timestamp" to 1_795_300_000_000L, "size" to "LARGE", "preparation" to null, "comment" to null, "foodIds" to emptyList<String>(),
            ),
            Tables.dayTags to arrayOf("date" to "2026-11-21", "timestamp" to null, "comment" to null),
            Tables.medicationEntries to arrayOf("date" to "2026-11-21", "timestamp" to 1_795_300_000_000L, "dose" to null, "comment" to null),
            Tables.nightEntries to arrayOf("date" to "2026-11-21", "wakeTime" to 1_795_300_000_000L, "drinkVolumeMl" to null, "comment" to null),
            Tables.episodes to arrayOf(
                "date" to "2026-11-21", "startTime" to 1_795_300_000_000L, "endTime" to null, "grade" to 1, "suspectedFoodIds" to emptyList<String>(),
                "suspectedTagIds" to emptyList<String>(), "comment" to null,
            ),
            Tables.symptomEntries to arrayOf(
                "date" to "2026-11-21", "timestamp" to 1_795_300_000_000L, "timeApprox" to false, "severity" to 1, "durationMin" to null, "comment" to null,
            ),
            Tables.medicationSchedules to arrayOf(
                "startDate" to "2026-11-02", "endDate" to null, "dose" to null, "timesPerDay" to 3, "rampUpDays" to null, "comment" to null,
                "times" to clock(), "everyDays" to 1, "countsFrom" to 0L, "countsUntil" to 0L, "paused" to false,
            ),
            Tables.intakeExceptions to arrayOf("taken" to false, "dose" to null),
            Tables.trials to arrayOf(
                "foodItemId" to other, "startDate" to "2026-11-03", "endDate" to "2026-11-03", "amount" to null, "time" to null, "skippedDates" to emptyList<String>(),
                "verdict" to null, "comment" to null,
            ),
            Tables.vitalEntries to arrayOf(
                "date" to "2026-11-21", "timestamp" to 1_795_300_000_000L, "position" to "STANDING", "heartRate" to 90, "systolic" to null,
                "diastolic" to null, "spo2" to null, "comment" to null,
            ),
            Tables.profile to arrayOf<Pair<String, Any?>>(
                "name" to "Max Muster", "birthDate" to null, "bloodType" to null, *documents("2"), "emergencyPlan" to null,
                "emergencyPlanAuthor" to null, "emergencyPlanDate" to null, "anesthesiaNotes" to null, "notes" to null,
            ),
        )
        fun assertFields(side: SyncWorld.Side, spec: TableSpec, id: String, fields: Array<out Pair<String, Any?>>) {
            for ((field, value) in fields) {
                assertTrue(Values.same(value, side.value(spec, id, field)), "${spec.name}.$field on $side: ${side.value(spec, id, field)} instead of $value")
            }
        }

        val ids = first.mapValues { (spec, fields) -> phone.create(spec, *fields) }
        val episode = ids.getValue(Tables.episodes)
        phone.edit(Tables.symptomEntries, ids.getValue(Tables.symptomEntries), "episodeId" to episode)
        phone.sync()
        assertEquals(episode, server.value(Tables.symptomEntries, ids.getValue(Tables.symptomEntries), "episodeId"))
        for ((spec, fields) in first) assertFields(server, spec, ids.getValue(spec), fields)
        assertInStep()

        for ((spec, fields) in second) server.edit(spec, ids.getValue(spec), *fields)
        server.edit(Tables.symptomEntries, ids.getValue(Tables.symptomEntries), "episodeId" to null)
        phone.sync()
        for ((spec, fields) in second) assertFields(phone, spec, ids.getValue(spec), fields)
        assertInStep()

        // And back, each as a change of a row that both have.
        for ((spec, fields) in first) phone.edit(spec, ids.getValue(spec), *fields.filter { it.first != "date" || spec != Tables.dailyLogs }.toTypedArray())
        phone.sync()
        for ((spec, fields) in first) assertFields(server, spec, ids.getValue(spec), fields)
        assertInStep()

        // What nobody enters, because core knows it when a trial is started, ended or confirmed, and holds it back.
        val trial = ids.getValue(Tables.trials)
        val known = arrayOf<Pair<String, Any?>>(
            "beginsAt" to 1_793_610_000_000L, "endsAt" to 1_793_960_000_000L, "safetyConfirmedAt" to 1_793_600_000_000L, "safetyConfirmedFor" to listOf("$episode:3"), "held" to true,
        )
        val unknown = arrayOf<Pair<String, Any?>>("beginsAt" to null, "endsAt" to null, "safetyConfirmedAt" to null, "safetyConfirmedFor" to emptyList<String>(), "held" to false)
        for ((side, other) in listOf(phone to server, server to phone)) for (fields in listOf(known, unknown)) {
            side.put(Tables.trials, *fields, id = trial)
            phone.sync()
            assertFields(other, Tables.trials, trial, fields)
            assertInStep()
        }
    }

    private fun SyncWorld.lists() {
        val (a, b, c, d) = listOf("A", "B", "C", "D").map { server.create(Tables.foodItems, "name" to it) }
        val meal = server.create(Tables.mealEntries, "foodIds" to listOf(a, b))
        val reaction = server.create(Tables.episodes, "suspectedFoodIds" to listOf(a, b))
        phone.sync()
        phone.edit(Tables.mealEntries, meal, "foodIds" to listOf(a, b, c))
        server.edit(Tables.mealEntries, meal, "foodIds" to listOf(b, d))
        phone.edit(Tables.episodes, reaction, "suspectedFoodIds" to listOf(b))
        server.edit(Tables.episodes, reaction, "suspectedFoodIds" to listOf(a, b, d))
        phone.sync()
        assertEquals(listOf(b, c, d), server.value(Tables.mealEntries, meal, "foodIds"))
        assertEquals(listOf(b, d), server.value(Tables.episodes, reaction, "suspectedFoodIds"))
        assertInStep()
    }

    private fun SyncWorld.sameField() {
        val (first, second, third) = List(3) { server.create(Tables.drinkEntries, "volumeMl" to 200) }
        phone.sync()
        for (id in listOf(first, second)) {
            phone.edit(Tables.drinkEntries, id, "volumeMl" to 300)
            server.edit(Tables.drinkEntries, id, "volumeMl" to 400)
        }
        // The same change on both sides needs no question.
        phone.edit(Tables.drinkEntries, third, "volumeMl" to 500)
        server.edit(Tables.drinkEntries, third, "volumeMl" to 500)
        phone.sync()
        val issues = phone.sync.issues()
        assertEquals(setOf(first, second), issues.map { it.id }.toSet())
        for (issue in issues) {
            assertNull(issue.question)
            assertEquals(setOf("volumeMl"), issue.fields)
            assertEquals(300L, issue.phone.fields["volumeMl"])
            assertEquals(400L, issue.server!!.fields["volumeMl"])
            assertEquals("web", issue.serverUpdatedBy)
        }
        // Until then each side shows its own value.
        assertEquals(300L, phone.value(Tables.drinkEntries, first, "volumeMl"))
        assertEquals(400L, server.value(Tables.drinkEntries, first, "volumeMl"))

        phone.sync.answer("drink_entries", first, SyncAnswer.Fields(mapOf("volumeMl" to PHONE)))
        phone.sync.answer("drink_entries", second, SyncAnswer.Fields(mapOf("volumeMl" to SERVER)))
        phone.sync()
        assertEquals(300L, server.value(Tables.drinkEntries, first, "volumeMl"))
        assertEquals(400L, phone.value(Tables.drinkEntries, second, "volumeMl"))
        assertInStep()
    }

    private fun SyncWorld.together() {
        val (cetirizine, famotidine) = listOf("Cetirizin", "Famotidin").map { server.create(Tables.medicationDefs, "name" to it) }
        val intake = server.create(Tables.medicationEntries, "medicationDefId" to cetirizine, "dose" to 10.0, "comment" to "morgens")
        phone.sync()
        phone.edit(Tables.medicationEntries, intake, "medicationDefId" to famotidine, "dose" to 40.0)
        server.edit(Tables.medicationEntries, intake, "dose" to 20.0, "comment" to "mittags")
        phone.sync()
        val issue = phone.question()
        assertEquals(setOf("medicationDefId"), issue.fields)
        assertEquals(listOf(famotidine, 40.0), listOf(issue.phone.fields["medicationDefId"], issue.phone.fields["dose"]))
        assertEquals("mittags", phone.value(Tables.medicationEntries, intake, "comment"), "what only the server changed is taken")
        phone.sync.answer("medication_entries", intake, SyncAnswer.Fields(mapOf("medicationDefId" to SERVER)))
        assertEquals(cetirizine, phone.value(Tables.medicationEntries, intake, "medicationDefId"))
        assertEquals(20.0, phone.value(Tables.medicationEntries, intake, "dose"))
        phone.sync()
        assertInStep()
    }

    private fun SyncWorld.waitingRow() {
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.sync()
        phone.edit(Tables.drinkEntries, drink, "volumeMl" to 300, "comment" to "Handy")
        server.edit(Tables.drinkEntries, drink, "volumeMl" to 400)
        val other = phone.create(Tables.drinkEntries, "volumeMl" to 111)
        phone.sync()
        assertEquals(setOf("volumeMl"), phone.question().fields)
        assertNull(server.value(Tables.drinkEntries, drink, "comment"), "the row waits as a whole")
        assertEquals(111L, server.value(Tables.drinkEntries, other, "volumeMl"), "other rows do not")
        assertEquals(0, phone.sync.pending().count)

        // The server changes the row again: the question stays and shows the newer value, the rest is taken.
        val night = "isNight"
        server.edit(Tables.drinkEntries, drink, "volumeMl" to 450, night to true)
        phone.sync()
        val issue = phone.question()
        assertEquals(setOf("volumeMl"), issue.fields)
        assertEquals(450L, issue.server!!.fields["volumeMl"])
        assertEquals(true, phone.value(Tables.drinkEntries, drink, night))
        // Both now change the comment as well: another field to ask, the first is not forgotten.
        server.edit(Tables.drinkEntries, drink, "comment" to "Web")
        phone.sync()
        assertEquals(setOf("volumeMl", "comment"), phone.question().fields)

        // One answer at a time; then the person types the server's value, which answers the other.
        phone.sync.answer("drink_entries", drink, SyncAnswer.Fields(mapOf("comment" to PHONE)))
        assertEquals(setOf("volumeMl"), phone.question().fields)
        phone.edit(Tables.drinkEntries, drink, "volumeMl" to 450)
        phone.assertNoQuestions()
        phone.sync()
        assertEquals("Handy", server.value(Tables.drinkEntries, drink, "comment"))
        assertInStep()
    }

    // ---- Deletions -----------------------------------------------------------------------

    private fun SyncWorld.deletedOnServer() {
        val drinks = List(2) { server.create(Tables.drinkEntries, "volumeMl" to 200, "comment" to "Tee", "isNight" to true) }
        val day = server.create(Tables.dailyLogs, "weightMorningKg" to 60.0, "comment" to "gut")
        phone.sync()
        for (id in drinks) {
            phone.edit(Tables.drinkEntries, id, "volumeMl" to 300)
            server.delete(Tables.drinkEntries, id)
        }
        // A check-in is only deleted by an import.
        phone.edit(Tables.dailyLogs, day, "energyLevel" to 2)
        server.put(Tables.dailyLogs, id = day, deleted = true, source = "import")
        phone.sync()
        assertEquals(List(3) { SyncQuestion.DELETED_ON_SERVER }, phone.sync.issues().map { it.question })
        assertTrue(phone.isLive(Tables.drinkEntries, drinks[0]), "still there until the person decides")

        phone.sync.answer("drink_entries", drinks[0], SyncAnswer.Keep)
        phone.sync.answer("drink_entries", drinks[1], SyncAnswer.Delete)
        phone.sync.answer("daily_logs", day, SyncAnswer.Keep)
        phone.sync()
        assertEquals(listOf(300L, "Tee", true), listOf("volumeMl", "comment", "isNight").map { server.value(Tables.drinkEntries, drinks[0], it) })
        assertFalse(phone.isLive(Tables.drinkEntries, drinks[1]))
        assertEquals(listOf(60.0, "gut", 2L), listOf("weightMorningKg", "comment", "energyLevel").map { server.value(Tables.dailyLogs, day, it) })
        assertInStep()
    }

    private fun SyncWorld.deletedOnPhone() {
        val drinks = List(2) { server.create(Tables.drinkEntries, "volumeMl" to 200) }
        phone.sync()
        for (id in drinks) {
            phone.delete(Tables.drinkEntries, id)
            server.edit(Tables.drinkEntries, id, "volumeMl" to 400)
        }
        phone.sync()
        assertEquals(List(2) { SyncQuestion.DELETED_ON_PHONE }, phone.sync.issues().map { it.question })
        assertTrue(server.isLive(Tables.drinkEntries, drinks[0]))
        assertFalse(phone.isLive(Tables.drinkEntries, drinks[0]))

        phone.sync.answer("drink_entries", drinks[0], SyncAnswer.Keep)
        phone.sync.answer("drink_entries", drinks[1], SyncAnswer.Delete)
        phone.sync()
        assertEquals(400L, phone.value(Tables.drinkEntries, drinks[0], "volumeMl"))
        assertFalse(server.isLive(Tables.drinkEntries, drinks[1]))
        assertInStep()
    }

    private fun SyncWorld.plainDeletions() {
        val (here, there, both, never) = List(4) { server.create(Tables.drinkEntries) }
        phone.sync()
        phone.delete(Tables.drinkEntries, here)
        server.delete(Tables.drinkEntries, there)
        phone.edit(Tables.drinkEntries, both, "volumeMl" to 999)
        phone.delete(Tables.drinkEntries, both)
        server.edit(Tables.drinkEntries, both, "volumeMl" to 111)
        server.delete(Tables.drinkEntries, both)
        val unsent = phone.create(Tables.drinkEntries)
        phone.delete(Tables.drinkEntries, unsent)
        phone.sync()
        for (id in listOf(here, there, both)) assertFalse(server.isLive(Tables.drinkEntries, id) || phone.isLive(Tables.drinkEntries, id))
        assertNull(server.stored(Tables.drinkEntries, unsent), "the server never hears of it")
        assertTrue(phone.isLive(Tables.drinkEntries, never))
        assertInStep()

        // The entries of a deleted reaction stay, without the link – also one the phone adds before it knows.
        val symptom = server.create(Tables.symptomDefs)
        val reaction = server.create(Tables.episodes)
        val known = server.create(Tables.symptomEntries, "symptomDefId" to symptom, "episodeId" to reaction)
        phone.sync()
        server.delete(Tables.episodes, reaction)
        val added = phone.create(Tables.symptomEntries, "symptomDefId" to symptom, "episodeId" to reaction)
        phone.sync()
        for (id in listOf(known, added)) assertNull(server.value(Tables.symptomEntries, id, "episodeId"))
        assertInStep()
    }

    private fun SyncWorld.deletedWhileOpen() {
        val drinks = List(2) { server.create(Tables.drinkEntries, "volumeMl" to 200) }
        phone.sync()
        for (id in drinks) {
            phone.edit(Tables.drinkEntries, id, "volumeMl" to 300)
            server.edit(Tables.drinkEntries, id, "volumeMl" to 400)
        }
        phone.sync()
        for (id in drinks) phone.delete(Tables.drinkEntries, id)
        phone.sync()
        for (issue in phone.sync.issues()) assertEquals(SyncQuestion.DELETED_ON_PHONE to setOf("volumeMl"), issue.question to issue.fields)
        for (id in drinks) assertTrue(server.isLive(Tables.drinkEntries, id))
        phone.sync.answer("drink_entries", drinks[0], SyncAnswer.Delete)
        phone.sync.answer("drink_entries", drinks[1], SyncAnswer.Keep)
        // Kept, it still has two values.
        assertEquals(null to setOf("volumeMl"), phone.question().let { it.question to it.fields })
        phone.sync.answer("drink_entries", drinks[1], SyncAnswer.Fields(mapOf("volumeMl" to PHONE)))
        phone.sync()
        assertFalse(server.isLive(Tables.drinkEntries, drinks[0]))
        assertEquals(300L, server.value(Tables.drinkEntries, drinks[1], "volumeMl"))
        assertInStep()
    }

    private fun SyncWorld.reactionLinks() {
        val symptom = server.create(Tables.symptomDefs)
        val reactions = List(2) { server.create(Tables.episodes) }
        phone.sync()
        val added = reactions.map { reaction ->
            phone.delete(Tables.episodes, reaction)
            server.edit(Tables.episodes, reaction, "comment" to "Web")
            server.create(Tables.symptomEntries, "symptomDefId" to symptom, "episodeId" to reaction)
        }
        phone.sync()
        for ((reaction, entry) in reactions.zip(added)) assertEquals(reaction, phone.value(Tables.symptomEntries, entry, "episodeId"))
        // Until the person decides, the entry can be edited like any other.
        phone.edit(Tables.symptomEntries, added[0], "comment" to "Handy")
        phone.sync()
        assertEquals("Handy", server.value(Tables.symptomEntries, added[0], "comment"))
        phone.sync.answer("episodes", reactions[0], SyncAnswer.Keep)
        phone.sync.answer("episodes", reactions[1], SyncAnswer.Delete)
        phone.sync()
        assertEquals(reactions[0], server.value(Tables.symptomEntries, added[0], "episodeId"))
        assertNull(server.value(Tables.symptomEntries, added[1], "episodeId"))
        assertInStep()
    }

    // ---- Catalogues ----------------------------------------------------------------------

    private fun SyncWorld.inUse() {
        val foods = List(3) { server.create(Tables.foodItems, "name" to "Speise $it") }
        phone.sync()
        // Food challenges stay on the server; what the phone hears of them is not that they use an entry.
        for (id in foods) server.put(Tables.foodChallenges, "foodItemId" to id, "startDate" to today, "status" to "PLANNED")
        for (id in foods) phone.delete(Tables.foodItems, id)
        phone.sync()
        assertEquals(List(3) { SyncQuestion.IN_USE }, phone.sync.issues().map { it.question })
        phone.sync.answer("food_items", foods[0], SyncAnswer.Archive)
        phone.sync.answer("food_items", foods[1], SyncAnswer.Keep)
        // It cannot be deleted, so that is no answer.
        phone.sync.answer("food_items", foods[2], SyncAnswer.Delete)
        assertEquals(foods[2], phone.question().id)
        phone.sync.answer("food_items", foods[2], SyncAnswer.Keep)
        phone.sync()
        assertEquals(false, server.value(Tables.foodItems, foods[0], "isActive"))
        assertEquals(true, phone.value(Tables.foodItems, foods[1], "isActive"))
        assertInStep()
    }

    private fun SyncWorld.inUseByNews() {
        val food = server.create(Tables.foodItems)
        phone.sync()
        phone.delete(Tables.foodItems, food)
        val meal = server.create(Tables.mealEntries, "foodIds" to listOf(food))
        phone.sync()
        assertEquals(SyncQuestion.IN_USE, phone.question().question)
        assertEquals(listOf(food), phone.value(Tables.mealEntries, meal, "foodIds"))
        phone.sync.answer("food_items", food, SyncAnswer.Archive)
        phone.sync()
        assertEquals(false, server.value(Tables.foodItems, food, "isActive"))
        assertInStep()
    }

    private fun SyncWorld.comesBackArchived() {
        val (food, changed) = List(2) { server.create(Tables.foodItems, "name" to "Speise $it", "notes" to "frisch") }
        val tag = server.create(Tables.tags)
        phone.sync()
        server.delete(Tables.foodItems, food)
        server.delete(Tables.foodItems, changed)
        server.delete(Tables.tags, tag)
        val meal = phone.create(Tables.mealEntries, "foodIds" to listOf(food, changed))
        val reaction = phone.create(Tables.episodes, "suspectedTagIds" to listOf(tag))
        phone.edit(Tables.foodItems, changed, "tolerance" to "SAFE")
        phone.sync()
        assertEquals(listOf(food, changed), server.value(Tables.mealEntries, meal, "foodIds"))
        assertEquals(listOf(tag), server.value(Tables.episodes, reaction, "suspectedTagIds"))
        assertEquals(listOf(false, "Speise 0", "frisch"), listOf("isActive", "name", "notes").map { server.value(Tables.foodItems, food, it) })
        assertEquals(listOf(false, "SAFE"), listOf("isActive", "tolerance").map { server.value(Tables.foodItems, changed, it) })
        assertEquals(false, server.value(Tables.tags, tag, "isActive"))
        assertInStep()
    }

    private fun SyncWorld.staysDeleted() {
        val food = server.create(Tables.foodItems)
        val meal = server.create(Tables.mealEntries, "foodIds" to listOf(food))
        val reaction = server.create(Tables.episodes)
        val other = server.create(Tables.episodes)
        val symptom = server.create(Tables.symptomDefs)
        val entry = server.create(Tables.symptomEntries, "symptomDefId" to symptom, "episodeId" to reaction)
        phone.sync()
        phone.edit(Tables.mealEntries, meal, "size" to "SMALL")
        server.edit(Tables.mealEntries, meal, "foodIds" to emptyList<String>())
        server.edit(Tables.symptomEntries, entry, "episodeId" to other)
        server.delete(Tables.foodItems, food)
        server.delete(Tables.episodes, reaction)
        // The rows change once more, so with small pages the deletions arrive before the rows that no longer point there.
        server.edit(Tables.mealEntries, meal, "comment" to "ohne")
        server.edit(Tables.symptomEntries, entry, "comment" to "umgehängt")
        phone.sync(Net(pageSize = 1))
        assertFalse(phone.isLive(Tables.foodItems, food))
        assertEquals(other, phone.value(Tables.symptomEntries, entry, "episodeId"))
        assertEquals("SMALL", server.value(Tables.mealEntries, meal, "size"))
        assertInStep()
    }

    private fun SyncWorld.sameName() {
        val theirs = server.create(Tables.foodItems, "name" to "Reis", "notes" to "Basmati", "tolerance" to "SAFE")
        val blank = server.create(Tables.foodItems, "name" to "Apfel")
        val glass = server.create(Tables.containers, "name" to "Glas", "volumeMl" to 250, "sortOrder" to 3)
        val stress = server.create(Tables.tags, "name" to "Stress", "category" to "TRIGGER")
        val pills = server.create(Tables.medicationDefs, "name" to "Cetirizin", "unit" to "mg", "brand" to "Marke")

        val mine = phone.create(Tables.foodItems, "name" to "reis ", "tolerance" to "AVOID")
        val apple = phone.create(Tables.foodItems, "name" to "apfel", "notes" to "sauer", "category" to "FRUIT")
        val cup = phone.create(Tables.containers, "name" to "glas", "volumeMl" to 250, "sortOrder" to 9)
        val myStress = phone.create(Tables.tags, "name" to "STRESS", "category" to "TRIGGER")
        val myPills = phone.create(Tables.medicationDefs, "name" to "cetirizin", "unit" to "MG", "defaultDose" to 10.0)
        val meal = phone.create(Tables.mealEntries, "foodIds" to listOf(mine, apple))
        val drink = phone.create(Tables.drinkEntries, "containerId" to cup)
        val day = phone.create(Tables.dayTags, "tagId" to myStress)
        val reaction = phone.create(Tables.episodes, "suspectedFoodIds" to listOf(mine), "suspectedTagIds" to listOf(myStress))
        val intake = phone.create(Tables.medicationEntries, "medicationDefId" to myPills)
        val phase = phone.create(Tables.medicationSchedules, "medicationDefId" to myPills)
        val pen = buildJsonObject { put("medicationDefId", myPills); put("name", "Cetirizin"); put("dose", null as String?); put("instructions", null as String?) }
        phone.create(Tables.profile, "emergencyMeds" to JsonArray(listOf(pen)))
        phone.sync()

        // Only what differs is asked: here the tolerance. Spelling and order are the server's.
        val issue = phone.question()
        assertEquals(theirs to setOf("tolerance"), issue.id to issue.fields)
        assertEquals("AVOID" to "SAFE", issue.phone.fields["tolerance"] to issue.server!!.fields["tolerance"])
        assertEquals("Reis", phone.value(Tables.foodItems, theirs, "name"))
        phone.sync.answer("food_items", theirs, SyncAnswer.Fields(mapOf("tolerance" to PHONE)))
        phone.sync()
        assertEquals(listOf(theirs, blank).sorted(), server.value(Tables.mealEntries, meal, "foodIds"))
        assertEquals(listOf("sauer", "FRUIT", "Apfel"), listOf("notes", "category", "name").map { server.value(Tables.foodItems, blank, it) })
        assertEquals(listOf("AVOID", "Basmati"), listOf("tolerance", "notes").map { server.value(Tables.foodItems, theirs, it) })
        assertEquals(glass, server.value(Tables.drinkEntries, drink, "containerId"))
        assertEquals(3L, server.value(Tables.containers, glass, "sortOrder"))
        assertEquals(stress, server.value(Tables.dayTags, day, "tagId"))
        assertEquals(listOf(theirs), server.value(Tables.episodes, reaction, "suspectedFoodIds"))
        assertEquals(listOf(stress), server.value(Tables.episodes, reaction, "suspectedTagIds"))
        assertEquals(pills, server.value(Tables.medicationEntries, intake, "medicationDefId"))
        assertEquals(pills, server.value(Tables.medicationSchedules, phase, "medicationDefId"))
        assertEquals("Marke", server.value(Tables.medicationDefs, pills, "brand"))
        val saved = (server.value(Tables.profile, Ids.PROFILE_ID, "emergencyMeds") as JsonArray).single() as JsonObject
        assertEquals(JsonPrimitive(pills), saved["medicationDefId"])
        for ((spec, id) in listOf(Tables.foodItems to mine, Tables.containers to cup, Tables.tags to myStress, Tables.medicationDefs to myPills)) {
            assertNull(server.stored(spec, id), "the server never sees the phone's own entry")
        }
        assertInStep()
    }

    private fun SyncWorld.differentThings() {
        server.create(Tables.containers, "name" to "Glas", "volumeMl" to 250)
        server.create(Tables.tags, "name" to "Sport", "category" to "TRIGGER")
        server.create(Tables.medicationDefs, "name" to "Cetirizin", "unit" to "mg", "brand" to "Marke A")
        val rice = server.create(Tables.foodItems, "name" to "Reis")
        val apart = listOf(
            Tables.containers to phone.create(Tables.containers, "name" to "Glas", "volumeMl" to 300),
            Tables.tags to phone.create(Tables.tags, "name" to "Sport", "category" to "ACTIVITY"),
            Tables.medicationDefs to phone.create(Tables.medicationDefs, "name" to "Cetirizin", "unit" to "mg", "brand" to "Marke B"),
            Tables.medicationDefs to phone.create(Tables.medicationDefs, "name" to "Cetirizin", "unit" to "Stück"),
        )
        phone.sync()
        for ((spec, id) in apart) assertTrue(server.isLive(spec, id), spec.name)
        assertInStep()

        // The phone had the server's rice when the person made a second one: they want two.
        val second = phone.create(Tables.foodItems, "name" to "Reis")
        phone.sync()
        assertTrue(server.isLive(Tables.foodItems, second) && server.isLive(Tables.foodItems, rice))
        assertInStep()
    }

    private fun SyncWorld.order() {
        val food = server.create(Tables.foodItems)
        val meal = server.create(Tables.mealEntries, "foodIds" to listOf(food))
        val open = server.create(Tables.foodItems, "name" to "Milch")
        val waiting = server.create(Tables.mealEntries, "foodIds" to listOf(open), "comment" to "alt")
        phone.sync()
        // One run: a new entry before the meal that uses it, the old one after the meal that no longer does.
        val sent = ArrayList<List<String>>()
        val net = object : Net() {
            override fun sending(input: SyncPushInput) {
                sent += input.items.map { "${it.table}${if (it.deleted) "-" else ""}" }
            }
        }
        val fresh = phone.create(Tables.foodItems, "name" to "Hafer")
        phone.edit(Tables.mealEntries, meal, "foodIds" to listOf(fresh))
        phone.delete(Tables.foodItems, food)
        phone.sync(net)
        assertEquals(listOf(listOf("food_items", "meal_entries", "food_items-")), sent)
        assertInStep()

        // The meal waits for an answer, so the entry it used on the server waits too – without a question of its own.
        phone.edit(Tables.mealEntries, waiting, "comment" to "Handy", "foodIds" to emptyList<String>())
        server.edit(Tables.mealEntries, waiting, "comment" to "Web")
        phone.delete(Tables.foodItems, open)
        phone.sync()
        assertEquals(waiting, phone.question().id)
        assertTrue(server.isLive(Tables.foodItems, open))
        phone.sync.answer("meal_entries", waiting, SyncAnswer.Fields(mapOf("comment" to PHONE)))
        phone.sync()
        assertFalse(server.isLive(Tables.foodItems, open))
        assertInStep()
    }

    // ---- A connection that breaks --------------------------------------------------------

    /** Loses the first message of its kind: the phone's changes on the way there, or the server's answer. */
    private class Breaking(private val answer: Boolean) : Net() {
        override fun sending(input: SyncPushInput) {
            if (!answer) throw Lost()
        }

        override fun answering(answer: SyncPushResultDto) {
            if (this.answer) throw Lost()
        }
    }

    private fun SyncWorld.lostMessages() {
        for (answer in listOf(false, true)) {
            val food = phone.create(Tables.foodItems, "name" to "Speise $answer")
            val drink = phone.create(Tables.drinkEntries, "volumeMl" to 200)
            val day = phone.create(Tables.dailyLogs, "date" to if (answer) "2026-11-01" else "2026-11-02", "energyLevel" to 1)
            assertFalse(phone.sync(Breaking(answer)))
            assertEquals(answer, server.stored(Tables.drinkEntries, drink) != null)
            // Before the phone knows more, the person goes on.
            phone.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
            phone.edit(Tables.dailyLogs, day, "energyLevel" to 2)
            phone.sync()
            assertEquals(300L, server.value(Tables.drinkEntries, drink, "volumeMl"))
            assertEquals(2L, server.value(Tables.dailyLogs, day, "energyLevel"))
            assertTrue(server.isLive(Tables.foodItems, food))
            assertInStep()

            // A change and a deletion of rows both have.
            phone.edit(Tables.drinkEntries, drink, "volumeMl" to 400)
            phone.delete(Tables.foodItems, food)
            assertFalse(phone.sync(Breaking(answer)))
            phone.sync()
            assertEquals(400L, server.value(Tables.drinkEntries, drink, "volumeMl"))
            assertFalse(server.isLive(Tables.foodItems, food))
            assertInStep()

            // Created, sent without an answer, deleted.
            val gone = phone.create(Tables.drinkEntries)
            assertFalse(phone.sync(Breaking(answer)))
            phone.delete(Tables.drinkEntries, gone)
            phone.sync()
            assertFalse(server.isLive(Tables.drinkEntries, gone))
            assertInStep()
        }
    }

    private fun SyncWorld.afterLostAnswer() {
        val meal = server.create(Tables.mealEntries, "preparation" to "FRESH")
        phone.sync()
        // Sent and arrived, taken back on the phone, and then the web changes something else in the row.
        phone.edit(Tables.mealEntries, meal, "preparation" to "LEFTOVER")
        assertFalse(phone.sync(Breaking(answer = true)))
        phone.edit(Tables.mealEntries, meal, "preparation" to "FRESH")
        server.edit(Tables.mealEntries, meal, "comment" to "Web")
        phone.sync()
        assertEquals("FRESH", phone.value(Tables.mealEntries, meal, "preparation"))
        assertEquals(setOf("preparation"), phone.question().fields, "the phone cannot know who left the other value there")
        phone.sync.answer("meal_entries", meal, SyncAnswer.Fields(mapOf("preparation" to PHONE)))
        phone.sync()
        assertEquals(listOf("FRESH", "Web"), listOf("preparation", "comment").map { server.value(Tables.mealEntries, meal, it) })
        assertInStep()

        // The same with a check-in the phone made: emptied again after it had arrived.
        val day = phone.create(Tables.dailyLogs, "date" to "2026-11-01", "weightMorningKg" to 70.0)
        assertFalse(phone.sync(Breaking(answer = true)))
        phone.edit(Tables.dailyLogs, day, "weightMorningKg" to null)
        server.edit(Tables.dailyLogs, day, "comment" to "Web")
        phone.sync()
        assertNull(phone.value(Tables.dailyLogs, day, "weightMorningKg"))
        assertEquals(setOf("weightMorningKg"), phone.question().fields)
        phone.sync.answer("daily_logs", day, SyncAnswer.Fields(mapOf("weightMorningKg" to PHONE)))

        // A deletion arrived, and before the phone hears of it somebody brings the row back.
        val drink = server.create(Tables.drinkEntries)
        phone.sync()
        phone.delete(Tables.drinkEntries, drink)
        assertFalse(phone.sync(Breaking(answer = true)))
        server.put(Tables.drinkEntries, id = drink, deleted = false)
        phone.sync()
        assertTrue(server.isLive(Tables.drinkEntries, drink))
        assertEquals(SyncQuestion.DELETED_ON_PHONE, phone.question().question)
        phone.sync.answer("drink_entries", drink, SyncAnswer.Keep)
        phone.sync()
        assertInStep()
    }

    /** The phone's changes leave it, but do not reach the server yet. */
    private class Late : Net() {
        lateinit var input: SyncPushInput

        override fun sending(input: SyncPushInput) {
            this.input = input
            throw Lost()
        }
    }

    private fun SyncWorld.takenBack() {
        // The late change arrives before or after the phone has synced again; either way what the person did last counts.
        for (arrivesFirst in listOf(true, false)) {
            val meal = server.create(Tables.mealEntries, "preparation" to "FRESH")
            val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
            phone.sync()
            phone.edit(Tables.mealEntries, meal, "preparation" to "LEFTOVER")
            val change = Late().also { phone.sync(it) }
            phone.edit(Tables.mealEntries, meal, "preparation" to "FRESH")
            if (arrivesFirst) assertEquals("ok", server.push(1, change.input).results.single().status)
            phone.sync()
            if (!arrivesFirst) assertEquals("stale", server.push(1, change.input).results.single().status)
            phone.sync()
            assertEquals("FRESH", server.value(Tables.mealEntries, meal, "preparation"))
            assertInStep()

            // Kept although the server had deleted it – and then deleted after all.
            phone.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
            server.delete(Tables.drinkEntries, drink)
            phone.sync()
            phone.sync.answer("drink_entries", drink, SyncAnswer.Keep)
            val back = Late().also { phone.sync(it) }
            phone.delete(Tables.drinkEntries, drink)
            if (arrivesFirst) assertEquals("ok", server.push(1, back.input).results.single().status)
            phone.sync()
            if (!arrivesFirst) assertEquals("stale", server.push(1, back.input).results.single().status)
            phone.sync()
            assertFalse(server.isLive(Tables.drinkEntries, drink))
            assertInStep()
        }

        // The same with a note about an intake, which has a way of its own to be saved.
        val medication = server.create(Tables.medicationDefs)
        val note = server.create(Tables.intakeExceptions, "medicationDefId" to medication)
        phone.sync()
        phone.edit(Tables.intakeExceptions, note, "taken" to true)
        val change = Late().also { phone.sync(it) }
        phone.edit(Tables.intakeExceptions, note, "taken" to false)
        // Even if a server gave no new rev for it, the phone would not go on sending it forever.
        var tries = 0
        val done = phone.sync.run(
            changes = { server.changes(1, it, SyncService.PAGE) },
            push = { input ->
                if (++tries > 20) fail("the phone goes on sending ${input.items}")
                SyncPushResultDto(phone.sync.begin().mark!!, input.items.map { SyncResultDto(it.table, it.id, SyncResultDto.OK, row = SyncService.row(SyncWorld.table(Tables.intakeExceptions), server.stored(Tables.intakeExceptions, it.id)!!)) })
            },
        )
        assertFalse(done)
        assertTrue(phone.sync())
        assertEquals("stale", server.push(1, change.input).results.single().status)
        assertEquals(false, server.value(Tables.intakeExceptions, note, "taken"))
        assertInStep()
    }

    private fun SyncWorld.overtaken() {
        val known = server.create(Tables.mealEntries, "preparation" to "FRESH")
        phone.sync()
        val new = phone.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.edit(Tables.mealEntries, known, "preparation" to "LEFTOVER")
        val first = Late().also { phone.sync(it) }
        phone.edit(Tables.drinkEntries, new, "comment" to "Tee")
        phone.edit(Tables.mealEntries, known, "comment" to "Mittag")
        var results = emptyList<String>()
        phone.sync(object : Net() {
            override fun sending(input: SyncPushInput) {
                if (results.isEmpty()) results = server.push(1, first.input).results.map { it.status }
            }
        })
        assertEquals(listOf("ok", "ok"), results)
        // The phone recognises its own earlier versions, so there is nothing to ask.
        assertEquals(listOf(200L, "Tee"), listOf("volumeMl", "comment").map { server.value(Tables.drinkEntries, new, it) })
        assertEquals(listOf("LEFTOVER", "Mittag"), listOf("preparation", "comment").map { server.value(Tables.mealEntries, known, it) })
        assertInStep()
    }

    private fun SyncWorld.sameChange() {
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.sync()
        phone.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
        assertFalse(phone.sync(Breaking(answer = false)))
        phone.edit(Tables.drinkEntries, drink, "volumeMl" to 200)
        server.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
        // It looks like the phone's own change, but somebody else made it.
        phone.sync()
        assertEquals(setOf("volumeMl"), phone.question().fields)
        phone.sync.answerAll(SERVER)
        phone.sync()
        assertEquals(300L, phone.value(Tables.drinkEntries, drink, "volumeMl"))
        assertInStep()
    }

    private fun SyncWorld.answerInTime() {
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.sync()
        phone.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
        var glass = ""
        phone.sync(object : Net() {
            override fun sending(input: SyncPushInput) {
                if (glass.isNotEmpty()) return
                // Between storing the phone's change and answering, the web app links the row to an entry the phone
                // does not have yet.
                server.gap.afterWrite = {
                    glass = server.create(Tables.containers)
                    server.edit(Tables.drinkEntries, drink, "containerId" to glass, "comment" to "Web")
                }
            }

            override fun answering(answer: SyncPushResultDto) {
                if (phone.value(Tables.drinkEntries, drink, "isNight") == true) return
                val sent = SyncWorld.table(Tables.drinkEntries).content(answer.results.single().row!!).fields
                assertEquals(listOf(300L, null), listOf(sent["volumeMl"], sent["containerId"]))
                phone.edit(Tables.drinkEntries, drink, "isNight" to true)
            }
        })
        assertEquals(listOf(300L, glass, "Web", true), listOf("volumeMl", "containerId", "comment", "isNight").map { server.value(Tables.drinkEntries, drink, it) })
        assertInStep()
    }

    // ---- Forms ---------------------------------------------------------------------------

    private fun SyncWorld.openForm() {
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        val day = server.create(Tables.dailyLogs, "energyLevel" to 0)
        val gone = server.create(Tables.drinkEntries)
        server.create(Tables.profile, "notes" to "alt")
        phone.sync()
        val drinkForm = phone.open(Tables.drinkEntries, drink)
        val dayForm = phone.open(Tables.dailyLogs, day)
        val goneForm = phone.open(Tables.drinkEntries, gone)
        val profileForm = phone.open(Tables.profile, Ids.PROFILE_ID)
        server.edit(Tables.drinkEntries, drink, "volumeMl" to 400, "comment" to "Web")
        server.edit(Tables.dailyLogs, day, "energyLevel" to 1, "comment" to "Web")
        server.edit(Tables.drinkEntries, gone, "comment" to "Web")
        server.edit(Tables.profile, Ids.PROFILE_ID, "notes" to "Web")
        phone.sync()
        phone.assertNoQuestions()

        phone.save(drinkForm, "volumeMl" to 300, "isNight" to true)
        phone.save(dayForm, "energyLevel" to 2)
        phone.delete(goneForm)
        phone.save(profileForm, "notes" to "Handy", "name" to "Erika")
        val issues = phone.sync.issues().associateBy { it.id }
        assertEquals(setOf(drink, day, gone, Ids.PROFILE_ID), issues.keys)
        assertEquals(setOf("volumeMl"), issues.getValue(drink).fields)
        assertEquals(setOf("energyLevel"), issues.getValue(day).fields)
        assertEquals(SyncQuestion.DELETED_ON_PHONE, issues.getValue(gone).question)
        assertEquals(setOf("notes"), issues.getValue(Ids.PROFILE_ID).fields)
        assertEquals(listOf(300L, "Web", true), listOf("volumeMl", "comment", "isNight").map { phone.value(Tables.drinkEntries, drink, it) })
        assertEquals("Erika", phone.value(Tables.profile, Ids.PROFILE_ID, "name"))
        phone.sync.answerAll(PHONE)
        phone.sync()
        assertEquals(300L, server.value(Tables.drinkEntries, drink, "volumeMl"))
        assertFalse(server.isLive(Tables.drinkEntries, gone))
        assertInStep()

        // Two forms on this phone: the later edit of the same person simply counts.
        val form = phone.open(Tables.drinkEntries, drink)
        phone.edit(Tables.drinkEntries, drink, "volumeMl" to 500)
        phone.save(form, "volumeMl" to 600)
        phone.assertNoQuestions()
        phone.sync()
        assertEquals(600L, server.value(Tables.drinkEntries, drink, "volumeMl"))
        assertInStep()
    }

    private fun SyncWorld.openFormDeleted() {
        val drinks = List(2) { server.create(Tables.drinkEntries, "volumeMl" to 200, "comment" to "Tee") }
        phone.sync()
        val forms = drinks.map { phone.open(Tables.drinkEntries, it) }
        for (id in drinks) server.delete(Tables.drinkEntries, id)
        phone.sync()
        phone.save(forms[0], "volumeMl" to 300)
        assertEquals(SyncQuestion.DELETED_ON_SERVER, phone.question().question)
        phone.sync()
        assertFalse(server.isLive(Tables.drinkEntries, drinks[0]), "not before the person decides")
        phone.sync.answer("drink_entries", drinks[0], SyncAnswer.Keep)
        phone.sync()
        assertEquals(listOf(300L, "Tee"), listOf("volumeMl", "comment").map { server.value(Tables.drinkEntries, drinks[0], it) })
        // Deleting what is gone already is fine.
        phone.delete(forms[1])
        phone.sync()
        assertInStep()

        // What the person deleted on this phone does not come back with an old form.
        val form = phone.open(Tables.drinkEntries, drinks[0])
        phone.delete(Tables.drinkEntries, drinks[0])
        val refused = assertFailsWith<ApiException> { phone.save(form, "volumeMl" to 1) }
        assertEquals(ErrorCodes.DELETED, refused.code)
    }

    // ---- Two databases that already have something ----------------------------------------

    private fun SyncWorld.firstContact() {
        val (flush, itching, other) = SeedCatalog.symptoms.take(3).map { Ids.symptomId(it.key) }
        // The same day on both sides; each filled in something else, and one field differs.
        val day = server.create(Tables.dailyLogs, "date" to "2026-11-20", "weightMorningKg" to 60.0, "energyLevel" to 1)
        phone.create(Tables.dailyLogs, "date" to "2026-11-20", "comment" to "Handy", "energyLevel" to 2)
        server.create(Tables.profile, "name" to "Erika Muster", "notes" to "Web")
        phone.create(Tables.profile, "bloodType" to "0+", "notes" to "Handy")
        // Built-in symptoms exist on both sides; one renamed here, one archived there, one renamed on both.
        phone.edit(Tables.symptomDefs, flush, "name" to "Hitzewelle")
        server.edit(Tables.symptomDefs, itching, "isActive" to false)
        phone.edit(Tables.symptomDefs, other, "name" to "Handy")
        server.edit(Tables.symptomDefs, other, "name" to "Web")
        val drink = phone.create(Tables.drinkEntries)
        phone.sync()
        val issues = phone.sync.issues().associate { it.id to it.fields }
        assertEquals(mapOf(day to setOf("energyLevel"), Ids.PROFILE_ID to setOf("notes"), other to setOf("name")), issues)
        assertEquals(listOf(60.0, "Handy"), listOf("weightMorningKg", "comment").map { phone.value(Tables.dailyLogs, day, it) })
        assertEquals("Hitzewelle", server.value(Tables.symptomDefs, flush, "name"))
        assertEquals(false, phone.value(Tables.symptomDefs, itching, "isActive"))
        assertTrue(server.isLive(Tables.drinkEntries, drink))
        phone.sync.answerAll(SERVER)
        phone.sync()
        assertEquals(listOf("Erika Muster", "0+", "Web"), listOf("name", "bloodType", "notes").map { server.value(Tables.profile, Ids.PROFILE_ID, it) })
        assertInStep()
    }

    private fun SyncWorld.restored() {
        val food = server.create(Tables.foodItems, "name" to "Reis")
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        val deleted = server.create(Tables.drinkEntries)
        val renamed = Ids.symptomId(SeedCatalog.symptoms.first().key)
        val medication = server.create(Tables.medicationDefs)
        val old = server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-01-01")
        phone.sync()
        val backup = server.db.dump()
        // After the backup: changes, a new meal, a deletion, another phase.
        server.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
        server.edit(Tables.symptomDefs, renamed, "name" to "Hitzewelle")
        server.delete(Tables.drinkEntries, deleted)
        val meal = server.create(Tables.mealEntries, "foodIds" to listOf(food))
        server.edit(Tables.medicationSchedules, old, "endDate" to "2026-10-31")
        val new = server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-01")
        phone.sync()
        val unsent = phone.create(Tables.drinkEntries, "comment" to "unterwegs")

        server.restore(backup)
        val epochChanged = assertFailsWith<ApiException> { phone.sync() }
        assertEquals(409 to ErrorCodes.EPOCH_CHANGED, epochChanged.status to epochChanged.code)
        val push = assertFailsWith<ApiException> { server.push(1, SyncPushInput(phone.sync.begin().mark!!, emptyList())) }
        assertEquals(ErrorCodes.EPOCH_CHANGED, push.code)
        assertTrue(phone.isLive(Tables.mealEntries, meal), "nothing happens on the phone until the person decides")

        phone.sync.startOver()
        phone.sync()
        assertTrue(server.isLive(Tables.mealEntries, meal) && server.isLive(Tables.drinkEntries, unsent), "what the server lost comes back")
        val issues = phone.sync.issues().associateBy { it.id }
        assertEquals(setOf(drink, deleted, renamed, old, new), issues.keys)
        // The old phase is open again on the server, so there is no room for the new one until that is settled.
        assertEquals(setOf("startDate"), issues.getValue(old).fields)
        assertEquals(SyncQuestion.REJECTED to ErrorCodes.SCHEDULE_OVERLAP, issues.getValue(new).let { it.question to it.code })
        assertEquals(setOf("volumeMl"), issues.getValue(drink).fields)
        assertEquals(setOf("name"), issues.getValue(renamed).fields)
        assertEquals(SyncQuestion.DELETED_ON_PHONE, issues.getValue(deleted).question)
        phone.sync.answerAll(PHONE)
        phone.sync()
        assertEquals(300L, server.value(Tables.drinkEntries, drink, "volumeMl"))
        assertFalse(server.isLive(Tables.drinkEntries, deleted))
        assertInStep()
    }

    private fun SyncWorld.rolledBack() {
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.sync()
        val file = server.db.dump()
        phone.create(Tables.drinkEntries)
        phone.sync()
        // The database file is put back while the server is stopped: same epoch, but the last changes are gone. The web
        // app goes on and uses up their revs.
        server.db.load(file)
        assertEquals(ErrorCodes.EPOCH_CHANGED, assertFailsWith<ApiException> { phone.sync() }.code)
        repeat(5) { server.edit(Tables.drinkEntries, drink, "volumeMl" to 300 + it) }
        assertEquals(ErrorCodes.EPOCH_CHANGED, assertFailsWith<ApiException> { phone.sync() }.code)
        phone.sync.startOver()
        phone.sync()
        phone.sync.answerAll(SERVER)
        phone.sync()
        assertInStep()
    }

    /** A backup of the phone, made while it was in step, is put back when it is on its own again; later it meets the server once more. */
    private fun SyncWorld.putBack() {
        val (kept, deleted, changed, both) = List(4) { server.create(Tables.drinkEntries, "volumeMl" to 200 + it) }
        val food = server.create(Tables.foodItems, "name" to "Reis")
        server.put(Tables.foodChallenges, "foodItemId" to food, "startDate" to day(-1), "steps" to JsonArray(listOf(buildJsonObject { put("dayOffset", 0); put("time", now); put("outcome", "SEVERE") })))
        phone.sync()
        val backup = phone.db.dump()
        phone.delete(Tables.drinkEntries, deleted)
        phone.edit(Tables.drinkEntries, changed, "volumeMl" to 500)
        val later = phone.create(Tables.drinkEntries, "comment" to "danach")
        phone.sync()
        assertInStep()

        phone.sync.setActive(false)
        assertEquals(phone.sync.begin().let { it.since to it.mark }, assertNotNull(phone.sync.lastPosition()).let { it.since to it.mark })
        phone.db.load(backup)
        phone.sync.setActive(false)
        phone.sync.forget()
        assertNull(phone.sync.lastSuccess())
        assertNull(phone.sync.lastPosition())
        assertEquals(1, phone.db.read(Challenges::all).size, "how a challenge went is still known")
        server.edit(Tables.drinkEntries, both, "volumeMl" to 300)
        phone.sync.setActive(true)
        phone.sync()
        val issues = phone.sync.issues().associateBy { it.id }
        assertEquals(setOf(deleted, changed, both), issues.keys, "what is the same on both sides is no question: $kept, $food")
        assertEquals(SyncQuestion.DELETED_ON_SERVER, issues.getValue(deleted).question)
        assertEquals(List(2) { setOf("volumeMl") }, listOf(changed, both).map { issues.getValue(it).fields })
        assertTrue(phone.isLive(Tables.drinkEntries, deleted) && phone.isLive(Tables.drinkEntries, later))
        phone.sync.answerAll(PHONE)
        phone.sync()
        assertEquals(listOf<Any?>(201L, 202L, 203L), listOf(deleted, changed, both).map { server.value(Tables.drinkEntries, it, "volumeMl") })
        assertInStep()

        // Cleared while the phone was on its own, and then one state is brought back after the other until it is this one again. That a field
        // is empty is what the person wanted, also in a row that both sides could have made without knowing of each other.
        val checkIn = phone.create(Tables.dailyLogs, "energyLevel" to 1, "comment" to "Tippfehler")
        phone.create(Tables.profile, "bloodType" to "AB+", "notes" to "alt")
        phone.sync()
        assertInStep()
        phone.sync.setActive(false)
        phone.edit(Tables.dailyLogs, checkIn, "comment" to null)
        phone.edit(Tables.profile, Ids.PROFILE_ID, "bloodType" to null)
        phone.sync.forget()
        phone.sync.setActive(true)
        phone.sync()
        assertEquals(mapOf(checkIn to setOf("comment"), Ids.PROFILE_ID to setOf("bloodType")), phone.sync.issues().associate { it.id to it.fields })
        phone.sync.answerAll(PHONE)
        phone.sync()
        assertEquals(listOf<Any?>(null, null, "alt"), listOf(server.value(Tables.dailyLogs, checkIn, "comment"), server.value(Tables.profile, Ids.PROFILE_ID, "bloodType"), server.value(Tables.profile, Ids.PROFILE_ID, "notes")))
        assertInStep()
    }

    private fun SyncWorld.newVersion() {
        val foods = List(3) { server.create(Tables.foodItems, "name" to "Speise $it", "notes" to "Web $it") }
        phone.sync()
        // As if this version were the first to know `notes`: the phone's column is empty and nothing it noted has it.
        phone.db.write { sql ->
            sql.exec("UPDATE food_items SET notes = NULL")
            sql.exec("UPDATE sync_rows SET base = json_remove(base, '$.data.notes') WHERE tbl = 'food_items'")
            sql.exec("UPDATE sync_state SET value = 'an older version' WHERE key = 'loaded'")
        }
        phone.edit(Tables.foodItems, foods[1], "notes" to "Handy")
        phone.edit(Tables.foodItems, foods[2], "tolerance" to "SAFE")
        phone.sync(Net(pageSize = 7))
        assertEquals("Web 0", phone.value(Tables.foodItems, foods[0], "notes"))
        assertEquals("Web 2", phone.value(Tables.foodItems, foods[2], "notes"))
        assertEquals("SAFE", server.value(Tables.foodItems, foods[2], "tolerance"))
        val issue = phone.question()
        assertEquals(foods[1] to setOf("notes"), issue.id to issue.fields)
        phone.sync.answerAll(PHONE)
        phone.sync()
        assertEquals("Handy", server.value(Tables.foodItems, foods[1], "notes"))
        assertInStep()
    }

    /**
     * The app that is out there: it has no columns for the evening answer, but noted whole rows of the server. The new
     * version starts with the real migration.
     */
    private fun SyncWorld.olderNotes() {
        val answer = arrayOf("thirst" to 0, "nightRating" to 0, "complaints" to 1)
        val untouched = server.create(Tables.dailyLogs, "date" to "2026-11-20", "energyLevel" to 1, *answer)
        val changed = server.create(Tables.dailyLogs, "date" to "2026-11-21", "energyLevel" to 1, *answer)
        val sent = server.create(Tables.dailyLogs, "date" to "2026-11-22", "energyLevel" to 1, *answer)
        phone.sync()
        phone.edit(Tables.dailyLogs, sent, "energyLevel" to 2)
        assertFalse(phone.sync(object : Net() { override fun answering(answer: SyncPushResultDto) = throw Lost() }))

        val asked = Tables.dailyLogs.name
        phone.db.write { sql ->
            for ((field, _) in answer) {
                sql.exec("ALTER TABLE $asked DROP COLUMN $field")
                sql.exec("UPDATE sync_rows SET sent = json_remove(sent, '$[0].data.$field') WHERE sent IS NOT NULL")
                val noted = server.stored(Tables.dailyLogs, changed)!!.data[field]
                sql.exec("UPDATE sync_rows SET base = json_set(base, '$.data.$field', $noted) WHERE tbl = '$asked'")
            }
            sql.exec("DROP TABLE usual_meals")
            sql.exec("DROP TABLE trials")
            sql.exec("ALTER TABLE food_challenges DROP COLUMN safetyConfirmedFor")
            sql.exec("UPDATE sync_state SET value = '9:the version before' WHERE key = 'loaded'")
            sql.exec("UPDATE $asked SET energyLevel = 2, rev = rev + 100000 WHERE id = ?", changed)
            for (script in listOf("V10__evening.sql", "V11__trials.sql")) Migrations.split(Migrations.script(script)).forEach { sql.exec(it) }
        }
        phone.sync()
        phone.assertNoQuestions()
        for (id in listOf(untouched, changed, sent)) {
            for ((field, value) in answer) assertEquals(value.toLong(), server.value(Tables.dailyLogs, id, field), "$field of $id")
            assertEquals(if (id == untouched) 1L else 2L, server.value(Tables.dailyLogs, id, "energyLevel"))
        }
        assertInStep()
    }

    /** The version of the app that will keep it has never had it. So nothing is noted that looks as if it had. */
    private fun SyncWorld.newerServer() {
        val food = server.create(Tables.foodItems, "name" to "Speise")
        phone.sync()
        server.edit(Tables.foodItems, food, "notes" to "Web")
        val lost = object : Net() {
            var page: SyncPageDto? = null

            override fun loaded(page: SyncPageDto) {
                this.page = page
                throw Lost()
            }
        }
        assertFalse(phone.sync(lost))
        val page = assertNotNull(lost.page)
        phone.sync.take(page.copy(rows = page.rows.map { it.copy(data = JsonObject(it.data + ("later" to JsonPrimitive(1)))) }))
        assertEquals("Web", phone.value(Tables.foodItems, food, "notes"))
        assertFalse("later" in phone.notes(Tables.foodItems, food))
        phone.sync()
        assertInStep()
    }

    // ---- Phones --------------------------------------------------------------------------

    private fun SyncWorld.wrongClock() {
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.sync()
        // More than a day ahead; the server refuses rows created in the future, but not for this.
        val own = phone.create(Tables.drinkEntries, "comment" to "Handy")
        phone.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
        server.edit(Tables.drinkEntries, drink, "volumeMl" to 400)
        phone.sync()
        assertTrue((server.stored(Tables.drinkEntries, own)!!.data["createdAt"] as Long) <= now, "the server's time instead")
        assertEquals(setOf("volumeMl"), phone.question().fields, "not even the later clock decides")
        phone.sync.answerAll(SERVER)
        phone.sync()
        assertInStep()
    }

    private fun SyncWorld.twoPhones() {
        val (one, two) = phones
        val drink = one.create(Tables.drinkEntries, "volumeMl" to 200)
        one.sync(); two.sync()
        one.edit(Tables.drinkEntries, drink, "volumeMl" to 300)
        two.edit(Tables.drinkEntries, drink, "volumeMl" to 400)
        server.edit(Tables.drinkEntries, drink, "comment" to "Web")
        one.sync(); two.sync()
        assertEquals(300L, server.value(Tables.drinkEntries, drink, "volumeMl"))
        one.assertNoQuestions()
        assertEquals("device:phone-1", two.question().serverUpdatedBy)
        two.sync.answer("drink_entries", drink, SyncAnswer.Fields(mapOf("volumeMl" to PHONE)))
        two.sync(); one.sync()
        assertEquals(400L, one.value(Tables.drinkEntries, drink, "volumeMl"))
        assertInStep()

        // One deletes, the other keeps: the decision reaches the first without another question.
        one.edit(Tables.drinkEntries, drink, "comment" to "eins")
        two.delete(Tables.drinkEntries, drink)
        two.sync(); one.sync()
        assertEquals(SyncQuestion.DELETED_ON_SERVER, one.question().question)
        one.sync.answer("drink_entries", drink, SyncAnswer.Keep)
        one.sync(); two.sync()
        assertEquals("eins", two.value(Tables.drinkEntries, drink, "comment"))
        assertInStep()
    }

    // ---- What does not work at once ------------------------------------------------------

    private fun SyncWorld.refused() {
        // A row this server's rules do not allow, as if the phone were newer; the food and the meal belong together.
        val food = phone.create(Tables.foodItems, "name" to "Neu")
        phone.db.write { sql -> sql.exec("UPDATE food_items SET category = 'ALGAE' WHERE id = ?", food) }
        val meal = phone.create(Tables.mealEntries, "foodIds" to listOf(food))
        val drink = phone.create(Tables.drinkEntries)
        phone.sync()
        val issue = phone.question()
        assertEquals(SyncQuestion.REJECTED to food, issue.question to issue.id)
        assertEquals(ErrorCodes.VALIDATION, issue.code)
        assertTrue("category" in issue.message.orEmpty(), issue.message)
        assertTrue(server.isLive(Tables.drinkEntries, drink))
        assertNull(server.stored(Tables.mealEntries, meal), "the meal waits for its food")
        assertEquals(1, phone.sync.pending().count)
        // Tried once per sync (the meal along with it), still shown.
        val tries = ArrayList<Int>()
        phone.sync(object : Net() {
            override fun sending(input: SyncPushInput) {
                tries += input.items.size
            }
        })
        assertEquals(listOf(2), tries)
        assertEquals(SyncQuestion.REJECTED, phone.question().question)

        phone.edit(Tables.foodItems, food, "category" to "OTHER")
        phone.sync()
        assertEquals(listOf(food), server.value(Tables.mealEntries, meal, "foodIds"))
        assertInStep()
        // Deleted instead of put right.
        val never = phone.create(Tables.foodItems, "name" to "Nie")
        phone.db.write { sql -> sql.exec("UPDATE food_items SET category = 'ALGAE' WHERE id = ?", never) }
        phone.sync()
        assertEquals(never, phone.question().id)
        phone.delete(Tables.foodItems, never)
        phone.sync()
        assertInStep()
        // The change that frees an entry is refused, so the entry stays in use: that is no question of its own.
        phone.edit(Tables.mealEntries, meal, "foodIds" to emptyList<String>())
        phone.db.write { sql -> sql.exec("UPDATE meal_entries SET size = 'HUGE' WHERE id = ?", meal) }
        phone.delete(Tables.foodItems, food)
        phone.sync()
        assertEquals(SyncQuestion.REJECTED to meal, phone.question().let { it.question to it.id })
        phone.edit(Tables.mealEntries, meal, "size" to "LARGE")
        phone.sync()
        assertFalse(server.isLive(Tables.foodItems, food))
        assertInStep()
    }

    private fun SyncWorld.unknownSeed() {
        val seed = Ids.symptomId(SeedCatalog.symptoms.last().key)
        val row = server.db.dump().tables.getValue("symptom_defs").single { it["id"] == seed }
        server.db.write { sql -> sql.exec("DELETE FROM symptom_defs WHERE id = ?", seed) }
        val entry = phone.create(Tables.symptomEntries, "symptomDefId" to seed)
        phone.sync()
        assertEquals(entry to SyncQuestion.REJECTED, phone.question().let { it.id to it.question })
        // The server gets the update that brings the symptom.
        server.put(Tables.symptomDefs, "seedKey" to row["seedKey"], "organSystem" to row["organSystem"], "sortOrder" to row["sortOrder"], "createdAt" to 0L, id = seed, source = "seed")
        phone.sync()
        assertTrue(server.isLive(Tables.symptomEntries, entry))
        assertInStep()
    }

    private fun SyncWorld.pages() {
        val symptom = server.create(Tables.symptomDefs)
        val tag = server.create(Tables.tags, "symptomDefId" to symptom)
        val foods = List(3) { server.create(Tables.foodItems, "name" to "Speise $it") }
        val meal = server.create(Tables.mealEntries, "foodIds" to foods)
        val day = server.create(Tables.dayTags, "tagId" to tag)
        // Now everything a row points to is newer than the row itself.
        for (id in foods) server.edit(Tables.foodItems, id, "notes" to "später")
        server.edit(Tables.tags, tag, "color" to "#00ff00")
        server.edit(Tables.symptomDefs, symptom, "sortOrder" to 5)
        // Every page is a transaction of its own and would fail on a missing row.
        val remaining = ArrayList<Int>()
        phone.sync.setActive(true)
        phone.sync(object : Net(pageSize = 1) {
            override fun loading() {
                remaining += phone.sync.begin().since.toInt()
            }
        })
        assertTrue(remaining.size > SeedCatalog.symptoms.size, "one row per page")
        assertEquals(foods, phone.value(Tables.mealEntries, meal, "foodIds"))
        assertTrue(phone.isLive(Tables.dayTags, day))
        assertTrue(phone.sync.isActive())
        assertInStep()
    }

    private fun SyncWorld.interrupted() {
        repeat(20) { server.create(Tables.drinkEntries) }
        val own = phone.create(Tables.drinkEntries)
        val breaking = object : Net(pageSize = 10) {
            var pages = 0
            override fun loading() {
                if (++pages > 2) throw Lost()
            }
        }
        assertFalse(phone.sync(breaking))
        val since = phone.sync.begin().since
        assertTrue(since > 0)
        assertNull(phone.sync.lastSuccess())
        assertNull(server.stored(Tables.drinkEntries, own), "nothing is sent before everything is loaded")
        assertEquals(1 to phone.stored(Tables.drinkEntries, own)!!.updatedAt, phone.sync.pending().let { it.count to it.since })
        val asked = ArrayList<Long>()
        phone.sync(object : Net(pageSize = 10) {
            override fun loading() {
                asked += phone.sync.begin().since
            }
        })
        assertEquals(since, asked.first())
        assertNotNull(phone.sync.lastSuccess())
        assertInStep()
    }

    private fun SyncWorld.schedules() {
        val medication = server.create(Tables.medicationDefs)
        val phase = server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-01", "dose" to 10.0)
        phone.sync()
        assertEquals(10.0, phone.value(Tables.medicationSchedules, phase, "dose"))
        // The phone knows that the phase uses the medication.
        assertEquals(ErrorCodes.IN_USE, assertFailsWith<ApiException> { phone.delete(Tables.medicationDefs, medication) }.code)

        // Different things in one row; and the same days on both sides are asked.
        phone.edit(Tables.medicationSchedules, phase, "comment" to "abends")
        server.edit(Tables.medicationSchedules, phase, "rampUpDays" to 7)
        phone.sync()
        assertEquals(listOf("abends", 7L), listOf("comment", "rampUpDays").map { server.value(Tables.medicationSchedules, phase, it) })
        phone.edit(Tables.medicationSchedules, phase, "endDate" to "2026-11-10")
        server.edit(Tables.medicationSchedules, phase, "startDate" to "2026-11-03")
        phone.sync()
        assertEquals(setOf("startDate"), phone.question().fields)
        phone.sync.answer("medication_schedules", phase, SyncAnswer.Fields(mapOf("startDate" to PHONE)))
        phone.sync()
        assertEquals(listOf("2026-11-01", "2026-11-10"), listOf("startDate", "endDate").map { server.value(Tables.medicationSchedules, phase, it) })
        assertInStep()

        // Switched off for a while on the phone: two rows change together, and the web app has the same plan.
        server.edit(Tables.medicationSchedules, phase, "endDate" to null, "times" to JsonArray(listOf(JsonPrimitive("22:00"))), "countsFrom" to now)
        phone.sync()
        phone.plan(medication) { rev, p -> handle(Endpoints.stopMedication, ScheduleStopInput(rev, resumeOn = "2027-01-01"), p) }
        phone.sync()
        val (before, after) = server.all(SyncWorld.table(Tables.medicationSchedules)).values.filter { !it.deleted }.map { it.fields }.sortedBy { it["startDate"].toString() }
        // It is the night of 30 November, before the intake of that day.
        assertEquals(listOf("2026-11-01", "2026-11-29", "2027-01-01", null), listOf(before["startDate"], before["endDate"], after["startDate"], after["endDate"]))
        assertTrue(before["countsUntil"] != 0L && after["countsUntil"] == 0L)
        assertInStep()

        server.delete(Tables.medicationSchedules, phase)
        phone.sync()
        assertFalse(phone.isLive(Tables.medicationSchedules, phase))
        assertInStep()
    }

    private fun SyncWorld.makingRoom() {
        val medication = server.create(Tables.medicationDefs)
        val first = server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-01", "endDate" to "2026-11-10")
        val second = server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-11", "endDate" to "2026-11-20")
        phone.sync()
        // The later phase makes room for the first; then a third one takes the place of a deleted one. Sent in the wrong order.
        phone.edit(Tables.medicationSchedules, second, "startDate" to "2026-11-15")
        phone.edit(Tables.medicationSchedules, first, "endDate" to "2026-11-14")
        phone.edit(Tables.medicationSchedules, second, "comment" to "später")
        phone.sync()
        phone.assertNoQuestions()
        assertEquals("2026-11-14" to "2026-11-15", server.value(Tables.medicationSchedules, first, "endDate") to server.value(Tables.medicationSchedules, second, "startDate"))
        phone.delete(Tables.medicationSchedules, second)
        val third = phone.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-16")
        phone.sync()
        assertTrue(server.isLive(Tables.medicationSchedules, third))
        assertInStep()
    }

    private fun SyncWorld.overlapping() {
        for (byEnding in listOf(true, false)) {
            val medication = server.create(Tables.medicationDefs)
            phone.sync()
            val theirs = server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-01")
            val mine = phone.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-10")
            phone.sync()
            val issue = phone.question()
            assertEquals(listOf(mine, SyncQuestion.REJECTED, ErrorCodes.SCHEDULE_OVERLAP), listOf(issue.id, issue.question, issue.code))
            // The person sees both on the phone and ends the other one, or changes it from the day on which theirs begins.
            if (byEnding) {
                phone.edit(Tables.medicationSchedules, theirs, "endDate" to "2026-11-09")
            } else {
                phone.plan(medication) { _, _ ->
                    val input = ScheduleChangeInput("2026-11-10", 5.0, baseRev = phone.stored(Tables.medicationSchedules, theirs)!!.rev, newId = newId())
                    val changed = handle(Endpoints.changeSchedule, input, SyncWorld.Call(mapOf("id" to theirs)))
                    assertEquals(mine to 5.0, changed.id to changed.dose)
                }
            }
            phone.sync()
            assertTrue(server.isLive(Tables.medicationSchedules, mine))
            assertEquals("2026-11-09", server.value(Tables.medicationSchedules, theirs, "endDate"))
            assertInStep()
        }
    }

    private fun SyncWorld.intakes() {
        val medication = server.create(Tables.medicationDefs)
        server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-01", "times" to JsonArray(listOf(JsonPrimitive("22:00"))), "countsFrom" to 1_793_600_000_000L)
        phone.sync()
        fun note(side: SyncWorld.Side, date: String, vararg fields: Pair<String, Any?>) =
            side.create(Tables.intakeExceptions, "medicationDefId" to medication, "date" to date, *fields)
        // The same on both sides is no question, something else is.
        val same = note(server, "2026-11-05")
        assertEquals(same, note(phone, "2026-11-05"))
        val other = note(server, "2026-11-06")
        note(phone, "2026-11-06", "taken" to true, "dose" to 5.0)
        phone.sync()
        val issue = phone.question()
        assertEquals(other to setOf("taken"), issue.id to issue.fields)
        phone.sync.answer("intake_exceptions", other, SyncAnswer.Fields(mapOf("taken" to PHONE)))
        phone.sync()
        assertEquals(listOf(true, 5.0), listOf("taken", "dose").map { server.value(Tables.intakeExceptions, other, it) })
        assertInStep()
        // Taken after all: the row stays and says so everywhere.
        phone.edit(Tables.intakeExceptions, same, "taken" to true)
        phone.sync()
        assertEquals(true, server.value(Tables.intakeExceptions, same, "taken"))
        // Open while the server's change arrives.
        val form = phone.open(Tables.intakeExceptions, same)
        server.edit(Tables.intakeExceptions, same, "taken" to true, "dose" to 20.0)
        phone.sync()
        phone.save(form, "taken" to false)
        assertEquals(setOf("taken"), phone.question().fields)
        phone.sync.answer("intake_exceptions", same, SyncAnswer.Fields(mapOf("taken" to SERVER)))
        phone.sync()
        assertEquals(20.0, server.value(Tables.intakeExceptions, same, "dose"))
        assertInStep()
        // The web app does not merge.
        val stale = server.open(Tables.intakeExceptions, other)
        server.edit(Tables.intakeExceptions, other, "dose" to 7.5)
        assertEquals(ErrorCodes.STALE, assertFailsWith<ApiException> { server.save(stale, "taken" to false) }.code)
    }

    private fun SyncWorld.usualMeals() {
        val rice = server.create(Tables.foodItems, "name" to "Reis")
        val pear = server.create(Tables.foodItems, "name" to "Birne")
        val breakfast = server.create(Tables.usualMeals, "name" to "Frühstück", "time" to "08:00", "foodIds" to listOf(rice))
        phone.sync()
        assertEquals(listOf(rice), phone.value(Tables.usualMeals, breakfast, "foodIds"))

        // The evening answered on the phone and in the web app: the same entry, and nothing to ask.
        val same = server.enter(breakfast, "2026-11-20")
        assertEquals(same, phone.enter(breakfast, "2026-11-20"))
        phone.sync()
        assertInStep()
        // Entered at another time, that is a question; what either of them lists was eaten.
        phone.edit(Tables.usualMeals, breakfast, "foodIds" to listOf(rice, pear))
        val other = server.enter(breakfast, "2026-11-21")
        phone.enter(breakfast, "2026-11-21", 1_795_246_800_000L)
        phone.sync()
        assertEquals(other to setOf("timestamp"), phone.question().let { it.id to it.fields })
        assertEquals(listOf(rice, pear).sorted(), phone.value(Tables.mealEntries, other, "foodIds"))
        phone.sync.answerAll(PHONE)
        phone.sync()
        assertEquals(1_795_246_800_000L, server.value(Tables.mealEntries, other, "timestamp"))
        assertEquals(listOf(rice, pear).sorted(), server.value(Tables.mealEntries, other, "foodIds"))
        assertInStep()

        // Foods taken out of it on both sides, even the last one; and one that a usual meal needs comes back archived.
        phone.edit(Tables.usualMeals, breakfast, "foodIds" to listOf(rice))
        server.edit(Tables.usualMeals, breakfast, "foodIds" to listOf(pear))
        phone.sync()
        assertEquals(emptyList<String>(), server.value(Tables.usualMeals, breakfast, "foodIds"))
        assertInStep()
        val oats = server.create(Tables.foodItems, "name" to "Hafer")
        phone.sync()
        phone.edit(Tables.usualMeals, breakfast, "foodIds" to listOf(oats))
        server.delete(Tables.foodItems, oats)
        phone.sync()
        assertEquals(false, server.value(Tables.foodItems, oats, "isActive"))
        assertEquals(listOf(oats), server.value(Tables.usualMeals, breakfast, "foodIds"))
        // Entered here without knowing that it was entered and taken out again there: the person said both.
        val taken = server.enter(breakfast, "2026-11-19")
        server.delete(Tables.mealEntries, taken)
        assertEquals(taken, phone.enter(breakfast, "2026-11-19"))
        phone.sync()
        assertEquals(taken to SyncQuestion.DELETED_ON_SERVER, phone.question().let { it.id to it.question })
        phone.sync.answer(Tables.mealEntries.name, taken, SyncAnswer.Keep)
        phone.sync()
        assertTrue(server.isLive(Tables.mealEntries, taken))
        assertInStep()
        // The usual meal goes, its entries stay.
        phone.delete(Tables.usualMeals, breakfast)
        phone.sync()
        assertTrue(server.isLive(Tables.mealEntries, same) && !server.isLive(Tables.usualMeals, breakfast))
        assertInStep()
        // An entry made of foods that became one with those of the server moves along.
        val mine = phone.create(Tables.foodItems, "name" to "milch")
        val shake = phone.create(Tables.usualMeals, "name" to "Shake", "foodIds" to listOf(mine))
        val theirs = server.create(Tables.foodItems, "name" to "Milch")
        phone.sync()
        assertEquals(listOf(theirs), server.value(Tables.usualMeals, shake, "foodIds"))
        assertInStep()
    }

    private fun SyncWorld.trials() {
        val medication = server.create(Tables.medicationDefs)
        val usual = server.create(
            Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-01", "dose" to 20.0, "times" to JsonArray(listOf(JsonPrimitive("22:00"))),
            "countsFrom" to 1_793_600_000_000L,
        )
        phone.sync()
        // Another dose from today on, started on the phone: one row beside the plan.
        val id = newId()
        val trial = TrialInput("DOSE", medicationDefId = medication, dose = 40.0, times = listOf("21:00"), startDate = "2026-12-01", endDate = "2026-12-05", id = id, start = TrialStartInput())
        phone.call(Endpoints.trials.create, trial)
        assertFalse(phone.sync(object : Net() { override fun answering(answer: SyncPushResultDto) = throw Lost() }))
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf(1, 1), listOf(server, phone).map { side -> side.all(SyncWorld.table(Tables.medicationSchedules)).size })
        fun taken(side: SyncWorld.Side, day: String) = side.call(Endpoints.day, Unit, SyncWorld.Call(mapOf("date" to day))).standing.map { it.time to it.dose }
        assertEquals(listOf("21:00" to 40.0), taken(server, "2026-12-02"))
        assertInStep()

        // Left out on one day here, and ended there.
        phone.call(Endpoints.setTrialDay, TrialDayInput(done = false, baseRev = phone.stored(Tables.trials, id)!!.rev), SyncWorld.Call(mapOf("id" to id, "date" to "2026-12-02")))
        phone.sync()
        assertEquals(listOf("22:00" to 20.0), taken(server, "2026-12-02"))
        server.call(Endpoints.endTrial, TrialEndInput("2026-12-03", server.stored(Tables.trials, id)!!.rev), SyncWorld.Call(mapOf("id" to id)))
        phone.sync()
        assertEquals("2026-12-03" to listOf("2026-12-02"), phone.value(Tables.trials, id, "endDate") to phone.value(Tables.trials, id, "skippedDates"))
        assertEquals(listOf(listOf("21:00" to 40.0), listOf("22:00" to 20.0)), listOf("2026-12-03", "2026-12-04").map { taken(phone, it) })
        assertInStep()
        assertTrue(phone.isLive(Tables.medicationSchedules, usual))
        // Two of them on the same days, each started without knowing of the other: both stay, and the person sees them.
        val (here, there) = newId() to newId()
        phone.call(Endpoints.trials.create, trial.copy(startDate = "2026-12-10", endDate = "2026-12-12", id = here))
        server.call(Endpoints.trials.create, trial.copy(kind = "OMIT", dose = null, times = null, startDate = "2026-12-11", endDate = "2026-12-14", id = there))
        phone.sync()
        phone.assertNoQuestions()
        assertInStep()
        assertTrue(server.isLive(Tables.trials, here) && phone.isLive(Tables.trials, there))
        // It is about the medication: that cannot go while the trial is there.
        assertEquals(ErrorCodes.IN_USE, assertFailsWith<ApiException> { phone.delete(Tables.medicationDefs, medication) }.code)

        // Started and ended today: the moments travel along, in both directions.
        val now = newId()
        phone.call(Endpoints.trials.create, TrialInput("HABIT", title = "Spazieren", startDate = today, endDate = today, id = now, start = TrialStartInput()))
        phone.sync()
        val began = assertNotNull(phone.value(Tables.trials, now, "beginsAt"))
        assertEquals(began, server.value(Tables.trials, now, "beginsAt"))
        server.call(Endpoints.endTrial, TrialEndInput(today, server.stored(Tables.trials, now)!!.rev), SyncWorld.Call(mapOf("id" to now)))
        phone.sync()
        val ended = assertNotNull(server.value(Tables.trials, now, "endsAt"))
        assertEquals(listOf(today, ended), listOf("endDate", "endsAt").map { phone.value(Tables.trials, now, it) })
        assertInStep()
    }

    private fun SyncWorld.severe() {
        val oats = server.create(Tables.foodItems, "name" to "Hafer")
        phone.sync()
        // The web app knows of a severe reaction to it. The phone has no connection and plans the next trial, without a word.
        server.create(Tables.mealEntries, "date" to "2026-11-28", "timestamp" to 1_795_860_000_000L, "foodIds" to listOf(oats))
        val reaction = server.create(Tables.episodes, "date" to "2026-11-28", "startTime" to 1_795_863_600_000L, "grade" to 4)
        val id = newId()
        val trial = TrialInput("FOOD", foodItemId = oats, startDate = "2026-12-02", endDate = "2026-12-04", id = id, start = TrialStartInput())
        assertEquals(ErrorCodes.SAFETY_CONFIRMATION_REQUIRED, assertFailsWith<ApiException> { server.call(Endpoints.trials.create, trial) }.code)
        phone.call(Endpoints.trials.create, trial)
        fun states() = listOf(server, phone).map { it.call(Endpoints.trialList, Unit).single().state }
        assertEquals("PLANNED", phone.call(Endpoints.trialList, Unit).single().state)
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf("HELD", "HELD"), states())
        assertInStep()

        // Planned anew with the word of a doctor it begins, on both sides.
        fun anew(side: SyncWorld.Side, id: String, start: String, vararg said: Pair<String, Any?>) = side.edit(Tables.trials, id, "startDate" to start, "endDate" to "2026-12-08", *said)
        assertEquals(ErrorCodes.SAFETY_CONFIRMATION_REQUIRED, assertFailsWith<ApiException> { anew(phone, id, "2026-12-03") }.code)
        anew(phone, id, "2026-12-03", "start" to doctorKnows())
        phone.sync()
        assertEquals(listOf("PLANNED", "PLANNED"), states())
        assertInStep()

        // The other way round: both know the plan, and the phone alone what happened. The web app writes it down, too.
        server.delete(Tables.trials, id)
        server.edit(Tables.episodes, reaction, "grade" to 2)
        phone.sync()
        val again = server.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to oats, "startDate" to "2026-12-01", "endDate" to "2026-12-04")
        phone.sync()
        assertEquals(listOf("PLANNED", "PLANNED"), states())
        for (side in listOf(phone, server)) side.create(Tables.episodes, "startTime" to now - 60_000, "grade" to 3, "suspectedFoodIds" to listOf(oats))
        assertEquals(listOf("HELD", "HELD"), states())
        phone.sync()
        phone.assertNoQuestions()
        assertInStep()
        // Its first day is over: whatever is put right now, it did not begin.
        pass(days = 3)
        for (episode in server.all(SyncWorld.table(Tables.episodes)).keys) server.edit(Tables.episodes, episode, "grade" to 1)
        phone.sync()
        assertEquals(listOf("HELD", "HELD"), states())
        assertEquals(true, phone.value(Tables.trials, again, "held"))
        // And one that has begun without anybody knowing goes on, wherever something is entered since.
        val later = phone.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to oats, "startDate" to "2026-12-05", "endDate" to "2026-12-08")
        pass(days = 3)
        server.create(Tables.episodes, "date" to "2026-11-28", "startTime" to 1_795_863_600_000L, "grade" to 4, "suspectedFoodIds" to listOf(oats))
        phone.sync()
        assertEquals(listOf(false, false), listOf(server, phone).map { it.value(Tables.trials, later, "held") })
        assertInStep()
    }

    private fun SyncWorld.heldBack() {
        val oats = server.create(Tables.foodItems, "name" to "Hafer")
        val rice = server.create(Tables.foodItems, "name" to "Reis")
        fun plan(side: SyncWorld.Side, start: String, end: String = start) =
            side.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to oats, "startDate" to start, "endDate" to end, "start" to doctorKnows(false))
        fun held(id: String) = listOf(server, phone).map { it.value(Tables.trials, id, "held") }
        val trial = plan(server, "2026-12-02", "2026-12-03")
        phone.sync()

        // Only the web app has food challenges: the phone does not know of this severe reaction before it hears of it there.
        val step = buildJsonObject { put("dayOffset", 0); put("amount", "1 TL"); put("time", now); put("outcome", "SEVERE") }
        val challenge = server.put(Tables.foodChallenges, "foodItemId" to oats, "startDate" to today, "steps" to JsonArray(listOf(step)))
        server.create(Tables.mealEntries, "foodIds" to listOf(rice))
        assertEquals(listOf<Any?>(true, false), held(trial))
        phone.sync()
        assertEquals(listOf<Any?>(true, true), held(trial))
        assertInStep()
        // Whatever is entered on the phone, that is no reason to let it begin; nor is its first day without a connection.
        phone.create(Tables.mealEntries, "foodIds" to listOf(rice))
        phone.sync()
        pass(days = 2)
        phone.create(Tables.mealEntries, "foodIds" to listOf(rice))
        pass(days = 1)
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(true, true), held(trial))
        assertInStep()
        server.put(Tables.foodChallenges, id = challenge, deleted = true)
        phone.sync()

        // A plan that the server has not heard of yet, when the connection breaks after the phone has learned what happened.
        server.create(Tables.mealEntries, "date" to "2026-12-01", "timestamp" to now - 3 * 86_400_000, "foodIds" to listOf(oats))
        server.create(Tables.episodes, "date" to "2026-12-01", "startTime" to now - 3 * 86_400_000 + 3_600_000, "grade" to 4)
        val second = plan(phone, "2026-12-05")
        assertEquals(false, phone.value(Tables.trials, second, "held"))
        assertFalse(phone.sync(object : Net() { override fun sending(input: SyncPushInput) = throw Lost() }))
        assertEquals(true, phone.value(Tables.trials, second, "held"))
        phone.sync()
        assertEquals(listOf<Any?>(true, true), held(second))
        assertInStep()

        // Called off on one side, just when the other holds it back by itself: that is nothing to decide.
        for ((holds, drops) in listOf(phone to server, server to phone)) {
            val other = server.create(Tables.foodItems, "name" to "Birne")
            val id = server.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to other, "startDate" to "2026-12-08", "endDate" to "2026-12-08")
            phone.sync()
            holds.create(Tables.episodes, "startTime" to now - 60_000, "grade" to 3, "suspectedFoodIds" to listOf(other))
            assertEquals(true, holds.value(Tables.trials, id, "held"))
            drops.delete(Tables.trials, id)
            phone.sync()
            assertInStep()
            assertFalse(server.isLive(Tables.trials, id))
        }

        // Without a common past, it is held back as soon as one side says so; nobody is asked about it.
        val pear = server.create(Tables.foodItems, "name" to "Apfel")
        val last = server.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to pear, "startDate" to "2026-12-09", "endDate" to "2026-12-09")
        phone.sync()
        server.create(Tables.episodes, "startTime" to now - 60_000, "grade" to 3, "suspectedFoodIds" to listOf(pear))
        phone.sync.startOver()
        phone.sync()
        assertEquals(listOf<Any?>(true, true), held(last))
        assertInStep()

        // Held back with what the phone has just sent, but the answer never came, and the person has changed it again since: they know what they
        // had said before, so there is nothing to ask. That goes for a new one and for one that both sides had known as something else.
        for ((known, date) in listOf(false to "2026-12-10", true to "2026-12-11")) {
            val (plum, fig) = listOf("Pflaume $known", "Feige $known").map { server.create(Tables.foodItems, "name" to it) }
            val changed = planned(plum, date..date).takeIf { known } ?: phone.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to fig, "startDate" to date, "endDate" to date)
            if (known) phone.edit(Tables.trials, changed, "foodItemId" to fig, "amount" to "2 Portionen")
            val busy = object : Net() {
                // Entered in the web app at this very moment.
                override fun sending(input: SyncPushInput) = reacts(server, fig).let { }

                override fun answering(answer: SyncPushResultDto) = throw Lost()
            }
            assertFalse(phone.sync(busy))
            assertEquals(listOf<Any?>(true, false), held(changed))
            phone.edit(Tables.trials, changed, "amount" to "3 Portionen")
            phone.sync()
            phone.assertNoQuestions()
            assertEquals("3 Portionen" to listOf<Any?>(true, true), server.value(Tables.trials, changed, "amount") to held(changed))
            assertInStep()
        }
    }

    /** A food that is planned to be eaten on [days], known on both sides. */
    private fun SyncWorld.planned(food: String, days: ClosedRange<String>): String =
        server.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to food, "startDate" to days.start, "endDate" to days.endInclusive).also { phone.sync() }

    private fun SyncWorld.day(n: Int): String = LocalDate.parse(today).plusDays(n.toLong()).toString()

    /** Something severe came of eating [food]; it is entered right away and may still go [on]. */
    private fun SyncWorld.reacts(side: SyncWorld.Side, food: String, on: Boolean = false): String =
        side.create(Tables.episodes, "startTime" to now - 60_000, "endTime" to now.takeUnless { on }, "grade" to 3, "suspectedFoodIds" to listOf(food))

    private fun SyncWorld.both(trial: String, field: String): List<Any?> = listOf(server, phone).map { it.value(Tables.trials, trial, field) }

    private fun SyncWorld.plannedAnew() {
        fun food(name: String) = server.create(Tables.foodItems, "name" to name)
        fun SyncWorld.Side.planAnew(id: String, from: String, to: String) = edit(Tables.trials, id, "startDate" to from, "endDate" to to, "start" to doctorKnows())

        // The phone has no connection. It holds back what was planned, and the person begins that very day. When the server hears of the
        // reaction, it holds back the old plan, too.
        val oats = food("Hafer")
        val running = planned(oats, day(1)..day(3))
        reacts(phone, oats)
        assertEquals(true, phone.value(Tables.trials, running, "held"))
        phone.planAnew(running, today, day(3))
        val began = phone.value(Tables.trials, running, "beginsAt")
        pass(days = 1)
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(false, false), both(running, "held"))
        assertEquals(listOf(began, began), both(running, "beginsAt"))
        assertInStep()
        server.delete(Tables.trials, running)

        // Planned anew for a later day.
        val rice = food("Reis")
        val later = planned(rice, day(1)..day(2))
        reacts(phone, rice)
        phone.planAnew(later, day(3), day(4))
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(false, false), both(later, "held"))
        assertInStep()
        server.delete(Tables.trials, later)

        // The other way round: begun in the web app, while only the phone knows what happened.
        val pear = food("Birne")
        val byHand = planned(pear, day(2)..day(6))
        reacts(phone, pear)
        assertEquals(true, phone.value(Tables.trials, byHand, "held"))
        server.edit(Tables.trials, byHand, "startDate" to today)
        pass(days = 2)
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(false, false), both(byHand, "held"))
        assertInStep()
        server.delete(Tables.trials, byHand)

        // While the person still has to say which days are right, it does not begin on those that it was held back on.
        for (side in SyncSide.entries) {
            val apple = food("Apfel $side")
            val open = planned(apple, day(1)..day(2))
            reacts(server, apple)
            phone.sync()
            assertEquals(listOf<Any?>(true, true), both(open, "held"))
            server.planAnew(open, day(4), day(5))
            phone.edit(Tables.trials, open, "endDate" to day(3))
            phone.sync()
            assertEquals(listOf<Any?>(false, true), both(open, "held"))
            phone.sync.answer("trials", open, SyncAnswer.Fields(mapOf(phone.question().fields.single() to side)))
            phone.sync()
            assertEquals(List(2) { side == SyncSide.PHONE }, both(open, "held"))
            assertInStep()
            server.delete(Tables.trials, open)
        }

        // Something else is to be tried, just when the server holds back what it was, or lets that begin on another day and holds it back then.
        for (moved in listOf(false, true)) {
            val (nut, seed) = food("Nuss $moved") to food("Mohn $moved")
            val other = planned(nut, day(1)..day(5))
            if (moved) server.edit(Tables.trials, other, "startDate" to day(2))
            reacts(server, nut)
            assertEquals(true, server.value(Tables.trials, other, "held"))
            phone.edit(Tables.trials, other, "foodItemId" to seed)
            phone.sync()
            phone.assertNoQuestions()
            assertEquals(listOf<Any?>(false, false), both(other, "held"))
            assertInStep()
            server.delete(Tables.trials, other)
        }

        // Both plan it anew for the same day, and then only the server hears of something else. They meet after that day.
        val plum = food("Pflaume")
        val same = planned(plum, day(1)..day(1))
        reacts(server, plum)
        phone.sync()
        for (side in listOf(phone, server)) side.planAnew(same, day(2), day(2))
        reacts(server, plum, on = true)
        assertEquals(listOf<Any?>(true, false), both(same, "held"))
        pass(days = 3)
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(true, true), both(same, "held"))
        assertInStep()
    }

    private fun SyncWorld.doctorsWord() {
        fun trial(food: String, days: ClosedRange<String>) =
            TrialInput("FOOD", foodItemId = food, startDate = days.start, endDate = days.endInclusive, id = newId(), start = TrialStartInput(safetyConfirmed = true))
        val oats = server.create(Tables.foodItems, "name" to "Hafer")
        phone.sync()
        val light = phone.create(Tables.episodes, "startTime" to now, "grade" to 2, "suspectedFoodIds" to listOf(oats))
        val severe = reacts(phone, oats, on = true)
        val ahead = phone.call(Endpoints.trials.create, trial(oats, day(5)..day(6))).id

        // What was entered on the phone before counts as known, whenever the server hears of it; also if the entry is completed later.
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(ahead, "held"))
        server.edit(Tables.episodes, severe, "comment" to "Text")
        phone.edit(Tables.episodes, severe, "endTime" to now)
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(ahead, "held"))
        assertInStep()
        // Whatever else is changed about the trial, on whichever side, the word stands. What got worse since, it was not about.
        phone.edit(Tables.trials, ahead, "amount" to "1 Portion", "endDate" to day(7))
        server.edit(Tables.trials, ahead, "comment" to "Text")
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(ahead, "held"))
        server.edit(Tables.episodes, light, "grade" to 4, "endTime" to now)
        phone.sync()
        assertEquals(listOf<Any?>(true, true), both(ahead, "held"))
        assertInStep()

        // The name of a habit in other letters is the same name: what was said about it stays.
        val habit = server.create(Tables.trials, "title" to "spazieren", "startDate" to day(-3), "endDate" to day(-3))
        val walk = server.create(Tables.trials, "title" to "spazieren", "startDate" to day(1), "endDate" to day(1))
        server.create(Tables.episodes, "date" to day(-3), "startTime" to now - 3 * 86_400_000, "endTime" to now - 3 * 86_400_000 + 60_000, "grade" to 3)
        phone.sync()
        assertEquals(listOf<Any?>(true, true), both(walk, "held"))
        server.edit(Tables.trials, walk, "startDate" to day(2), "endDate" to day(2), "start" to doctorKnows())
        phone.edit(Tables.trials, walk, "title" to "Spazieren")
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(false, false), both(walk, "held"))
        assertInStep()
        for (trial in listOf(habit, walk)) server.delete(Tables.trials, trial)

        // Both sides have the person say it while the trial goes on, each about what was entered there: that is no question, and all of it counts.
        val rice = server.create(Tables.foodItems, "name" to "Reis")
        phone.sync()
        val running = phone.call(Endpoints.trials.create, trial(rice, today..day(1))).id
        phone.sync()
        val reactions = listOf(phone, server).map { side ->
            reacts(side, rice).also { side.edit(Tables.trials, running, "endDate" to day(2), "start" to doctorKnows()) }
        }
        // The web app has asked last; whatever one of the two covers is covered.
        val said = server.value(Tables.trials, running, "safetyConfirmedAt")
        assertTrue(said != phone.value(Tables.trials, running, "safetyConfirmedAt"))
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf(said, said), both(running, "safetyConfirmedAt"))
        assertEquals(List(2) { reactions.map { "$it:3" }.sorted() }, both(running, "safetyConfirmedFor"))
        for (side in listOf(server, phone)) assertTrue(side.call(Endpoints.trialReport, Unit, SyncWorld.Call(mapOf("id" to running))).group.safety.confirmed)
        assertInStep()

        // The answer never came, and the server has cut what a clock ahead of it said: no question either.
        val pear = server.create(Tables.foodItems, "name" to "Birne")
        val moved = planned(pear, day(8)..day(9))
        reacts(phone, pear)
        phone.edit(Tables.trials, moved, "startDate" to day(9), "start" to doctorKnows())
        phone.put(Tables.trials, "safetyConfirmedAt" to now + 30_000, id = moved)
        assertFalse(phone.sync(object : Net() { override fun answering(answer: SyncPushResultDto) = throw Lost() }))
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(false, false), both(moved, "held"))
        assertTrue(phone.value(Tables.trials, moved, "safetyConfirmedAt") as Long <= now)
        assertInStep()

    }

    /** What there is to confirm when [change] is refused. */
    private fun asked(change: () -> Unit): ChallengeSafetyDto {
        val refused = assertFailsWith<ApiException> { change() }
        assertEquals(ErrorCodes.SAFETY_CONFIRMATION_REQUIRED, refused.code)
        return McasJson.decodeFromJsonElement(ChallengeSafetyDto.serializer(), assertNotNull(refused.details))
    }

    /** The person has read the question and says that a doctor knows of that. */
    private fun ChallengeSafetyDto.confirmed(): Pair<String, Any?> = "start" to McasJson.encodeToJsonElement(TrialStartInput.serializer(), TrialStartInput(safetyConfirmed = true, safetyConfirmedFor = known))

    private fun SyncWorld.toldOnThePhone() {
        fun severeStep(time: Long?) = buildJsonObject { put("dayOffset", 0); put("amount", "1 TL"); time?.let { put("time", it) }; put("outcome", "SEVERE") }
        fun challenge(food: String, vararg steps: JsonObject) = server.put(Tables.foodChallenges, "foodItemId" to food, "startDate" to today, "steps" to JsonArray(steps.toList()))
        fun entered(food: String, daysAgo: Int) = (now - daysAgo * 86_400_000L).let { at ->
            server.create(Tables.episodes, "date" to day(-daysAgo), "startTime" to at - 60_000, "endTime" to at, "grade" to 3, "suspectedFoodIds" to listOf(food))
        }
        fun start(food: String, from: Int, known: List<String>?) =
            phone.call(Endpoints.trials.create, TrialInput("FOOD", foodItemId = food, startDate = day(from), endDate = day(from), id = newId(), start = TrialStartInput(known != null, known))).id
        fun checked(food: String) =
            phone.call(Endpoints.trialCheck, Unit, SyncWorld.Call(emptyMap(), mapOf("kind" to "FOOD", "foodItemId" to food, "startDate" to day(2), "endDate" to day(2))))

        // A reaction in the web app goes on, and the phone has not heard of it. It asks about an older one.
        val oats = server.create(Tables.foodItems, "name" to "Hafer")
        val old = entered(oats, daysAgo = 2)
        phone.sync()
        val new = server.create(Tables.episodes, "startTime" to now - 3_600_000, "grade" to 4, "suspectedFoodIds" to listOf(oats))
        val shown = checked(oats).safety
        assertEquals(listOf("$old:3"), shown.known)
        val trial = start(oats, from = 2, known = shown.known)
        phone.sync()
        assertEquals(listOf<Any?>(true, true), both(trial, "held"))
        assertEquals(List(2) { listOf("$old:3") }, both(trial, "safetyConfirmedFor"), "nobody has said anything about the other one")
        for (side in listOf(server, phone)) {
            assertEquals(setOf("$old:3", "$new:4"), asked { side.edit(Tables.trials, trial, "startDate" to day(3), "endDate" to day(3)) }.known.toSet())
        }
        assertInStep()

        // Only the web app has food challenges, but the phone hears how their steps went. What the person says about an old reaction is not
        // about that, as long as the phone has not heard of it.
        pass(days = 1)
        val nut = server.create(Tables.foodItems, "name" to "Nuss")
        val known = entered(nut, daysAgo = 9)
        phone.sync()
        val challenge = challenge(nut, severeStep(now - 3_600_000))
        val held = start(nut, from = 12, known = checked(nut).safety.known)
        phone.sync()
        assertEquals(listOf<Any?>(true, true), both(held, "held"))
        val step = "$challenge#0@$today"
        val (first, second) = day(13) to day(14)
        fun move(to: String, vararg said: Pair<String, Any?>) = phone.edit(Tables.trials, held, "startDate" to to, "endDate" to to, *said)
        val question = asked { move(first) }
        assertEquals(setOf("$known:3", "$step:0"), question.known.toSet())
        assertEquals(listOf(null, challenge), question.reasons.map { it.challengeId }.sortedBy { it != null })
        assertEquals(question, asked { move(first, "start" to McasJson.encodeToJsonElement(TrialStartInput.serializer(), TrialStartInput(true, listOf("$known:3")))) })
        move(first, question.confirmed())
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf<Any?>(false, false), both(held, "held"))
        assertInStep()
        // The next trial is asked about at once, on whichever side, and also one that begins right away.
        assertEquals(setOf("$known:3", "$step:0"), checked(nut).safety.known.toSet())
        assertEquals(question.known.toSet(), asked { start(nut, from = 0, known = null) }.known.toSet())

        // It stays so when something else is noted about the challenge, or its time is put right. The same step on another day is something else.
        fun noted(vararg said: Pair<String, Any?>) {
            server.put(Tables.foodChallenges, *said, id = challenge)
            server.holdBack()
            phone.sync()
        }
        noted("comment" to "Text", "steps" to JsonArray(listOf(severeStep(now))))
        assertEquals(listOf<Any?>(false, false), both(held, "held"))
        pass(days = 1)
        noted("steps" to JsonArray(listOf(severeStep(now))))
        assertEquals(listOf<Any?>(true, true), both(held, "held"))
        move(second, asked { move(second) }.confirmed())
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(held, "held"))
        assertInStep()

        // What was eaten in a step without being in the journal may be behind a reaction, too: both sides see it the same way.
        pass(days = 4)
        val rice = server.create(Tables.foodItems, "name" to "Reis")
        val eaten = challenge(rice, buildJsonObject { put("dayOffset", 0); put("amount", "1 TL"); put("time", now - 7_200_000) })
        val reaction = phone.create(Tables.episodes, "startTime" to now - 3_600_000, "grade" to 3)
        val late = planned(rice, day(5)..day(5))
        assertEquals(listOf<Any?>(true, true), both(late, "held"))
        assertEquals(listOf("$reaction:3"), checked(rice).safety.known)
        phone.edit(Tables.trials, late, "startDate" to day(6), "endDate" to day(6), "start" to doctorKnows())
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(late, "held"))
        // The end of the reaction is entered: that is nothing new.
        phone.edit(Tables.episodes, reaction, "endTime" to now)
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(late, "held"))
        assertInStep()

        // The phone also knows that one goes on, and forgets the one that is deleted; it is told so without any other news.
        server.put(Tables.foodChallenges, "status" to "ACTIVE", id = eaten)
        phone.sync()
        assertTrue(checked(rice).challenge)
        server.put(Tables.foodChallenges, id = eaten, deleted = true)
        phone.sync()
        assertEquals(false to emptyList(), checked(rice).let { it.challenge to it.safety.known })
        assertInStep()

        // Another server has none of them, or others.
        server.put(Tables.foodChallenges, id = challenge, deleted = true)
        phone.sync.startOver()
        phone.sync()
        assertEquals(listOf("$known:3"), checked(nut).safety.known)
        assertInStep()

        // A step without a time gets one: it is the same step.
        val pear = server.create(Tables.foodItems, "name" to "Birne")
        val untimed = challenge(pear, severeStep(null))
        val planned = planned(pear, day(7)..day(7))
        server.edit(Tables.trials, planned, "startDate" to day(8), "endDate" to day(8), "start" to doctorKnows())
        server.put(Tables.foodChallenges, "steps" to JsonArray(listOf(severeStep(now))), id = untimed)
        server.holdBack()
        assertEquals(false, server.value(Tables.trials, planned, "held"))
    }

    private fun SyncWorld.farFromHome() {
        fun severeStep(time: Long) = buildJsonObject { put("dayOffset", 0); put("amount", "1 TL"); put("time", time); put("outcome", "SEVERE") }
        fun at(daysAgo: Int, time: String, zone: ZoneId = SYNC_ZONE) = LocalDate.parse(day(-daysAgo)).atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
        fun reasons(food: String) = listOf(server, phone).map { side ->
            side.call(Endpoints.trialCheck, Unit, SyncWorld.Call(emptyMap(), mapOf("kind" to "FOOD", "foodItemId" to food, "startDate" to day(5), "endDate" to day(5)))).safety
        }

        // Steps on days that are others where the phone is.
        for ((n, time) in listOf("05:30", "18:00").withIndex()) {
            val food = server.create(Tables.foodItems, "name" to "Speise $n")
            server.put(Tables.foodChallenges, "foodItemId" to food, "startDate" to day(-1), "steps" to JsonArray(listOf(severeStep(at(1, time)))))
            val trial = planned(food, day(4)..day(5))
            assertEquals(listOf<Any?>(true, true), both(trial, "held"), "at $time")
            val (there, here) = reasons(food)
            assertEquals(there, here)
            phone.edit(Tables.trials, trial, "startDate" to day(5), asked { phone.edit(Tables.trials, trial, "startDate" to day(5)) }.confirmed())
            phone.sync()
            assertEquals(listOf<Any?>(false, false), both(trial, "held"), "at $time")
            assertInStep()
            server.delete(Tables.trials, trial)
        }

        // Without a time a food was eaten at any time of the day, and complaints late on the next day belong to it or not.
        val nut = server.create(Tables.foodItems, "name" to "Nuss")
        val breath = server.create(Tables.symptomDefs, "name" to "Atemnot", "organSystem" to "RESPIRATORY")
        server.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to nut, "startDate" to day(-3), "endDate" to day(-3))
        server.create(Tables.symptomEntries, "symptomDefId" to breath, "date" to day(-2), "timestamp" to at(2, "23:00"), "severity" to 2)
        val next = planned(nut, day(6)..day(6))
        assertEquals(listOf<Any?>(true, true), both(next, "held"))
        assertEquals(listOf(1, 1), reasons(nut).map { it.reasons.size })
        phone.edit(Tables.trials, next, "startDate" to day(7), "endDate" to day(7), "start" to doctorKnows())
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(next, "held"))
        assertInStep()

        // "At eight" is eight where the person is. What came two hours later has to do with it there, whatever the server's clock says.
        val pear = phone.create(Tables.foodItems, "name" to "Birne")
        phone.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to pear, "startDate" to day(-9), "endDate" to day(-9), "time" to "08:00")
        phone.create(Tables.episodes, "date" to day(-9), "startTime" to at(9, "10:00", phone.zone), "endTime" to at(9, "11:00", phone.zone), "grade" to 4)
        assertEquals(listOf<Int?>(4), reasons(pear).last().reasons.map { it.grade })
        fun again(known: List<String>?) = phone.call(Endpoints.trials.create, TrialInput("FOOD", foodItemId = pear, startDate = day(8), endDate = day(8), id = newId(), start = TrialStartInput(known != null, known))).id
        val more = again(asked { again(null) }.known)
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(more, "held"))
        assertInStep()

        // Its first day is over where the server is, but not yet further west. What is entered late then undoes nothing that has begun, on
        // neither side.
        val kiwi = server.create(Tables.foodItems, "name" to "Kiwi")
        val begun = planned(kiwi, day(1)..day(3))
        pass(days = 2)
        server.create(Tables.episodes, "date" to day(-4), "startTime" to at(4, "12:00"), "endTime" to at(4, "13:00"), "grade" to 3, "suspectedFoodIds" to listOf(kiwi))
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(begun, "held"))
        assertInStep()

        // On its own again, the phone goes by its own clock, and nobody tells it any more that a challenge goes on.
        val rice = server.create(Tables.foodItems, "name" to "Reis")
        server.put(Tables.foodChallenges, "foodItemId" to rice, "startDate" to today, "status" to "ACTIVE", "steps" to JsonArray(listOf(severeStep(now - 3_600_000))))
        phone.sync()
        fun challenged() = phone.call(Endpoints.trialCheck, Unit, SyncWorld.Call(emptyMap(), mapOf("kind" to "FOOD", "foodItemId" to rice, "startDate" to day(5), "endDate" to day(5)))).let { it.challenge to it.safety.required }
        assertEquals(true to true, challenged())
        phone.sync.setActive(false)
        assertEquals(false to true, challenged())
    }

    private fun SyncWorld.changedOnBothSides() {
        // The phone tries something else instead, the web app begins earlier, and they meet when that day is over. Nobody has seen it begin
        // if something severe happened with what it is about now; what happened with the other thing has nothing to do with it.
        for (holding in listOf(listOf(phone, server), listOf(phone), listOf(server), emptyList())) {
            val names = holding.joinToString()
            val (oats, seed) = listOf("Hafer $names", "Mohn $names").map { server.create(Tables.foodItems, "name" to it) }
            val trial = planned(oats, day(4)..day(6))
            phone.edit(Tables.trials, trial, "foodItemId" to seed)
            server.edit(Tables.trials, trial, "startDate" to day(1))
            if (phone in holding) reacts(phone, seed)
            if (server in holding) reacts(server, oats)
            assertEquals(listOf<Any?>(server in holding, phone in holding), both(trial, "held"))
            pass(days = 2)
            phone.sync()
            phone.assertNoQuestions()
            assertEquals(List(2) { phone in holding }, both(trial, "held"), "on $names")
            assertEquals(List(2) { if (phone in holding) "HELD" else "RUNNING" }, listOf(server, phone).map { side -> side.call(Endpoints.trialReport, Unit, SyncWorld.Call(mapOf("id" to trial))).group.state })
            assertInStep()
            server.delete(Tables.trials, trial)
            phone.sync()
        }
    }

    private fun SyncWorld.slowClock() {
        val oats = server.create(Tables.foodItems, "name" to "Hafer")
        // Entered in the web app and over since then, which the clock of the phone has yet to reach.
        server.create(Tables.episodes, "date" to today, "startTime" to now - 3_600_000, "endTime" to now, "grade" to 3, "suspectedFoodIds" to listOf(oats))
        phone.sync()
        val id = newId()
        phone.call(Endpoints.trials.create, TrialInput("FOOD", foodItemId = oats, startDate = day(3), endDate = day(4), id = id, start = TrialStartInput(safetyConfirmed = true)))
        phone.sync()
        assertEquals(listOf<Any?>(false, false), both(id, "held"))
        assertInStep()
    }

    private fun SyncWorld.triedOnBothSides() {
        val oats = server.create(Tables.foodItems, "name" to "Hafer")
        val fields = arrayOf<Pair<String, Any?>>("kind" to "FOOD", "title" to null, "foodItemId" to oats, "startDate" to "2026-11-10", "endDate" to "2026-11-20")
        val trial = server.create(Tables.trials, *fields)
        phone.sync()
        phone.edit(Tables.trials, trial, "skippedDates" to listOf("2026-11-12"))
        server.edit(Tables.trials, trial, "skippedDates" to listOf("2026-11-14"), "amount" to "2 Portionen")
        phone.sync()
        phone.assertNoQuestions()
        assertEquals(listOf("2026-11-12", "2026-11-14"), server.value(Tables.trials, trial, "skippedDates"))
        assertInStep()

        // Left out here just when the trial gets shorter there: what was said about the day is not lost, and reading leaves it out.
        phone.edit(Tables.trials, trial, "skippedDates" to listOf("2026-11-12", "2026-11-14", "2026-11-20"))
        server.edit(Tables.trials, trial, "endDate" to "2026-11-19")
        phone.sync()
        phone.assertNoQuestions()
        for (side in listOf(server, phone)) {
            assertEquals(listOf("2026-11-12", "2026-11-14", "2026-11-20"), side.value(Tables.trials, trial, "skippedDates"))
            assertEquals(listOf("2026-11-12", "2026-11-14"), side.call(Endpoints.trialList, Unit, SyncWorld.Call(emptyMap())).single().trials.single().skippedDates)
        }
        assertInStep()

        // Two ends, two verdicts: the person decides.
        phone.edit(Tables.trials, trial, "endDate" to "2026-11-15", "verdict" to "TOLERATED")
        server.edit(Tables.trials, trial, "endDate" to "2026-11-16", "verdict" to "UNCLEAR")
        phone.sync()
        assertEquals(setOf("startDate", "verdict"), phone.question().fields)
        phone.sync.answer(Tables.trials.name, trial, SyncAnswer.Fields(mapOf("startDate" to PHONE, "verdict" to SERVER)))
        phone.sync()
        assertEquals(listOf("2026-11-10", "2026-11-15", "UNCLEAR"), listOf("startDate", "endDate", "verdict").map { server.value(Tables.trials, trial, it) })
        assertInStep()

        // A food that was deleted there while it is tried here comes back archived.
        val pear = server.create(Tables.foodItems, "name" to "Birne")
        phone.sync()
        val other = phone.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to pear)
        server.delete(Tables.foodItems, pear)
        phone.sync()
        assertEquals(false, server.value(Tables.foodItems, pear, "isActive"))
        assertEquals(pear, server.value(Tables.trials, other, "foodItemId"))
        assertInStep()
        // Tried on both sides under one name: the foods become one, the trials stay two.
        val mine = phone.create(Tables.foodItems, "name" to "tomate")
        val here = phone.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to mine)
        val theirs = server.create(Tables.foodItems, "name" to "Tomate")
        val there = server.create(Tables.trials, "kind" to "FOOD", "title" to null, "foodItemId" to theirs)
        phone.sync()
        assertEquals(listOf(theirs, theirs), listOf(here, there).map { server.value(Tables.trials, it, "foodItemId") })
        phone.delete(Tables.trials, here)
        phone.sync()
        assertFalse(server.isLive(Tables.trials, here))
        assertInStep()
    }

    private fun SyncWorld.movedNotes() {
        val theirs = server.create(Tables.medicationDefs, "name" to "Cetirizin")
        for (date in listOf("2026-11-05", "2026-11-06")) server.create(Tables.intakeExceptions, "medicationDefId" to theirs, "date" to date)
        val mine = phone.create(Tables.medicationDefs, "name" to "cetirizin")
        val notes = listOf("2026-11-05" to false, "2026-11-06" to true, "2026-11-07" to false).map { (date, taken) ->
            phone.create(Tables.intakeExceptions, "medicationDefId" to mine, "date" to date, "taken" to taken, "dose" to 5.0.takeIf { taken })
        }
        phone.sync()
        for (id in notes) assertTrue(phone.stored(Tables.intakeExceptions, id)!!.deleted && server.stored(Tables.intakeExceptions, id) == null)
        // The first says the same as the server's, the second something else, the third is new there.
        fun moved(date: String) = Ids.intakeId(theirs, date, "22:00")
        assertEquals(moved("2026-11-06") to setOf("taken"), phone.question().let { it.id to it.fields })
        assertEquals(false, server.value(Tables.intakeExceptions, moved("2026-11-07"), "taken"))
        phone.sync.answerAll(PHONE)
        phone.sync()
        assertEquals(5.0, server.value(Tables.intakeExceptions, moved("2026-11-06"), "dose"))
        assertInStep()
    }

    private fun SyncWorld.deletedPhase() {
        val medication = server.create(Tables.medicationDefs)
        val (first, second) = listOf("2026-11-01" to "2026-11-10", "2026-11-11" to null).map { (start, end) ->
            server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to start, "endDate" to end)
        }
        val early = server.create(Tables.intakeExceptions, "medicationDefId" to medication, "date" to "2026-11-05")
        val late = server.create(Tables.intakeExceptions, "medicationDefId" to medication, "date" to "2026-11-15")
        phone.sync()
        val unseen = server.create(Tables.intakeExceptions, "medicationDefId" to medication, "date" to "2026-11-16")
        phone.delete(Tables.medicationSchedules, second)
        assertEquals(listOf(true, false), listOf(early, late).map { phone.isLive(Tables.intakeExceptions, it) })
        phone.sync()
        // What the phone did not know then stays, although nobody sees it now.
        assertEquals(listOf(true, false, true), listOf(early, late, unseen).map { server.isLive(Tables.intakeExceptions, it) })
        assertInStep()
        server.delete(Tables.medicationSchedules, first)
        phone.sync()
        assertFalse(phone.isLive(Tables.intakeExceptions, early) || phone.isLive(Tables.intakeExceptions, unseen))
        // Nothing keeps the medication in use any more; a note the server does not know yet goes with it.
        val lost = phone.create(Tables.intakeExceptions, "medicationDefId" to medication, "date" to "2026-11-20")
        server.delete(Tables.medicationDefs, medication)
        phone.sync()
        assertFalse(phone.isLive(Tables.medicationDefs, medication) || phone.isLive(Tables.intakeExceptions, lost))
        assertInStep()
    }

    private fun SyncWorld.replacedPhase() {
        val medication = server.create(Tables.medicationDefs)
        val wrong = server.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-01")
        phone.sync()
        // Set up again on the phone; the server refuses the new phase at first, for the wrong one is still there.
        phone.delete(Tables.medicationSchedules, wrong)
        val right = phone.create(Tables.medicationSchedules, "medicationDefId" to medication, "startDate" to "2026-11-03")
        val note = phone.create(Tables.intakeExceptions, "medicationDefId" to medication, "date" to "2026-11-05")
        phone.sync()
        assertTrue(server.isLive(Tables.medicationSchedules, right) && !server.isLive(Tables.medicationSchedules, wrong))
        assertTrue(server.isLive(Tables.intakeExceptions, note), "a note about the new phase does not go with the old one")
        assertInStep()
    }

    private fun SyncWorld.notesOfAMedication() {
        val (gone, planned) = List(2) { server.create(Tables.medicationDefs) }
        val (first, second) = listOf(gone, planned).map { server.create(Tables.intakeExceptions, "medicationDefId" to it) }
        phone.sync()
        // Deleted on the phone with everything noted about it, while the web goes on noting things.
        for (medication in listOf(gone, planned)) phone.delete(Tables.medicationDefs, medication)
        for (note in listOf(first, second)) server.edit(Tables.intakeExceptions, note, "taken" to true, "dose" to 5.0)
        // One of the two is taken regularly by now, so it may stay – and so may the note.
        server.create(Tables.medicationSchedules, "medicationDefId" to planned, "startDate" to "2026-11-01")
        phone.sync()
        assertEquals(setOf(planned, second), phone.sync.issues().map { it.id }.toSet())
        assertFalse(server.isLive(Tables.medicationDefs, gone) || server.isLive(Tables.intakeExceptions, first))
        phone.sync.answerAll(SERVER)
        phone.sync()
        assertEquals(5.0, phone.value(Tables.intakeExceptions, second, "dose"))
        assertInStep()

        // The question is there already when the medication goes, too.
        val medication = server.create(Tables.medicationDefs)
        val note = server.create(Tables.intakeExceptions, "medicationDefId" to medication)
        phone.sync()
        phone.edit(Tables.intakeExceptions, note, "taken" to true)
        server.edit(Tables.intakeExceptions, note, "taken" to true, "dose" to 5.0)
        phone.sync()
        assertEquals(note, phone.question().id)
        phone.delete(Tables.medicationDefs, medication)
        assertEquals(emptyList(), phone.sync.issues())
        phone.sync()
        assertFalse(server.isLive(Tables.medicationDefs, medication) || server.isLive(Tables.intakeExceptions, note))
        assertInStep()
    }

    private fun SyncWorld.origins() {
        // The night fix of old imports looks at the origin of a row, so it must survive.
        val night = server.put(Tables.nightEntries, "date" to today, "wakeTime" to now, source = "import")
        val web = server.create(Tables.drinkEntries)
        phone.sync()
        assertEquals("import" to "web", phone.stored(Tables.nightEntries, night)!!.origin to phone.stored(Tables.drinkEntries, web)!!.origin)
        phone.edit(Tables.nightEntries, night, "comment" to "Handy")
        phone.sync()
        assertEquals("import" to "device:phone-1", server.stored(Tables.nightEntries, night)!!.let { it.origin to it.updatedBy })
        assertEquals("import", phone.stored(Tables.nightEntries, night)!!.origin)
        assertInStep()
    }

    private fun SyncWorld.answerAll() {
        fun disagree(side: SyncSide) {
            val foods = List(2) { server.create(Tables.foodItems, "name" to "$side $it", "notes" to "alt") }
            val drinks = List(3) { server.create(Tables.drinkEntries, "volumeMl" to 200) }
            phone.sync()
            phone.edit(Tables.foodItems, foods[0], "notes" to "Handy")
            server.edit(Tables.foodItems, foods[0], "notes" to "Web")
            phone.delete(Tables.foodItems, foods[1])
            server.create(Tables.mealEntries, "foodIds" to listOf(foods[1]))
            phone.edit(Tables.drinkEntries, drinks[0], "volumeMl" to 300)
            server.delete(Tables.drinkEntries, drinks[0])
            phone.delete(Tables.drinkEntries, drinks[1])
            server.edit(Tables.drinkEntries, drinks[1], "volumeMl" to 400)
            phone.edit(Tables.drinkEntries, drinks[2], "volumeMl" to 300, "comment" to "Handy")
            phone.delete(Tables.drinkEntries, drinks[2])
            server.edit(Tables.drinkEntries, drinks[2], "volumeMl" to 400)
            phone.sync()
            assertEquals(5, phone.sync.issues().size)
            phone.sync.answerAll(side)
            phone.assertNoQuestions()
            phone.sync()
            assertInStep()
            val phoneWins = side == PHONE
            assertEquals(if (phoneWins) "Handy" else "Web", server.value(Tables.foodItems, foods[0], "notes"))
            assertEquals(!phoneWins, server.value(Tables.foodItems, foods[1], "isActive"))
            assertEquals(listOf(phoneWins, !phoneWins, !phoneWins), drinks.map { server.isLive(Tables.drinkEntries, it) })
            if (!phoneWins) assertEquals(listOf(400L, "Handy"), listOf("volumeMl", "comment").map { server.value(Tables.drinkEntries, drinks[2], it) })
        }
        disagree(PHONE)
        disagree(SERVER)
    }

    private fun SyncWorld.strictServer() {
        val drink = server.create(Tables.drinkEntries, "volumeMl" to 200)
        phone.sync()
        val mark = phone.sync.begin().mark!!
        val rev = server.stored(Tables.drinkEntries, drink)!!.rev
        fun push(vararg items: SyncWriteDto) = server.push(1, SyncPushInput(mark, items.toList())).results
        fun volume(ml: Int) = buildJsonObject { put("volumeMl", ml) }

        // The second of two changes on the same rev is stale, and so is one for a row somebody else made.
        assertEquals(listOf("ok", "stale"), push(SyncWriteDto("drink_entries", drink, rev, data = volume(300)), SyncWriteDto("drink_entries", drink, rev, data = volume(400))).map { it.status })
        assertEquals("stale", push(SyncWriteDto("drink_entries", drink, 0, data = volume(500))).single().status)
        assertEquals("stale", push(SyncWriteDto("drink_entries", newId(), 7, data = volume(500))).single().status)
        assertEquals(300L, server.value(Tables.drinkEntries, drink, "volumeMl"))
        val day = Ids.dailyLogId("2026-11-20")
        val (medication, unknown) = server.create(Tables.medicationDefs) to newId()
        fun leftOut(medication: String) = buildJsonObject { put("medicationDefId", medication); put("date", today); put("time", "22:00"); put("taken", false) }
        val wrong = push(
            SyncWriteDto("no_such_table", newId(), 0),
            SyncWriteDto("lab_results", newId(), 0),
            SyncWriteDto("drink_entries", "not-an-id", 0, data = buildJsonObject { put("date", today); put("timestamp", now); put("volumeMl", 1) }),
            SyncWriteDto("drink_entries", newId(), 0, data = volume(1)),
            SyncWriteDto("drink_entries", newId(), 0, data = buildJsonObject { put("date", today); put("timestamp", now); put("volumeMl", 999_999) }),
            SyncWriteDto("daily_logs", newId(), 0, data = buildJsonObject { put("date", "2026-11-20") }),
            SyncWriteDto("daily_logs", day, 0, deleted = false, data = buildJsonObject { put("date", "not a date") }),
            SyncWriteDto("profile", newId(), 0, data = buildJsonObject { put("name", "X") }),
            SyncWriteDto("medication_schedules", newId(), 0),
            SyncWriteDto("intake_exceptions", Ids.intakeId(unknown, today, "22:00"), 0, data = leftOut(unknown)),
            SyncWriteDto("intake_exceptions", Ids.intakeId(medication, today, "21:00"), 0, data = leftOut(medication)),
        )
        assertEquals(List(11) { "rejected" }, wrong.map { it.status }, wrong.toString())
        // A field this server does not know, or may not be set by a phone, is left out; the rest counts.
        val seed = Ids.symptomId(SeedCatalog.symptoms.first().key)
        val newer = push(
            SyncWriteDto("drink_entries", drink, server.stored(Tables.drinkEntries, drink)!!.rev, data = buildJsonObject { put("volumeMl", 350); put("temperature", 40) }),
            SyncWriteDto("symptom_defs", seed, server.stored(Tables.symptomDefs, seed)!!.rev, data = buildJsonObject { put("seedKey", "other"); put("sortOrder", 77) }),
            SyncWriteDto("daily_logs", day, 0, data = buildJsonObject { put("date", "2026-11-20"); put("energyLevel", 1); put("mood", 3) }),
        )
        assertEquals(List(3) { "ok" }, newer.map { it.status }, newer.toString())
        assertEquals(350L, server.value(Tables.drinkEntries, drink, "volumeMl"))
        assertEquals(SeedCatalog.symptoms.first().key, server.value(Tables.symptomDefs, seed, "seedKey"))
        assertEquals(77L, server.value(Tables.symptomDefs, seed, "sortOrder"))
        // A deletion is final, except for a phone that names it.
        val gone = server.create(Tables.drinkEntries, "volumeMl" to 100, "comment" to "Tee").also { server.delete(Tables.drinkEntries, it) }
        val deletion = server.stored(Tables.drinkEntries, gone)!!.rev
        assertEquals("stale", push(SyncWriteDto("drink_entries", gone, deletion - 1, data = volume(120))).single().status)
        val back = push(SyncWriteDto("drink_entries", gone, deletion, data = volume(120))).single()
        assertEquals("ok" to false, back.status to back.row!!.deleted)
        assertEquals(listOf(120L, "Tee"), listOf("volumeMl", "comment").map { server.value(Tables.drinkEntries, gone, it) })

        // Limits and parameters.
        val many = SyncPushInput(mark, List(SyncService.MAX_PUSH + 1) { SyncWriteDto("drink_entries", newId(), 0) })
        assertEquals(400, assertFailsWith<ApiException> { server.push(1, many) }.status)
        for (request in listOf<() -> Unit>(
            { server.sync.changes(-1, null, listOf("tags")) },
            { server.sync.changes(5, null, listOf("tags")) },
            { server.sync.changes(0, null, emptyList()) },
            { server.sync.changes(0, null, listOf("lab_results")) },
            { server.sync.changes(0, null, listOf("tags"), 0) },
            { server.sync.changes(0, null, listOf("tags"), SyncService.MAX_PAGE + 1) },
        )) assertEquals(400, assertFailsWith<ApiException> { request() }.status)
        for (bad in listOf("", "x", "epoch-1", "epoch-1.5.7", "epoch-2.0.null")) {
            assertEquals(ErrorCodes.EPOCH_CHANGED, assertFailsWith<ApiException> { server.sync.changes(0, bad, listOf("tags")) }.code, "mark '$bad'")
        }
        // Another phone asks for fewer tables and gets only those.
        assertEquals(setOf("tags"), server.sync.changes(0, null, listOf("tags")).rows.map { it.table }.toSet() + "tags")
    }
}
