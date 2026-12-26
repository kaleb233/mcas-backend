package com.mcas.core.contract

import com.mcas.core.Ids
import com.mcas.core.api.ApiException
import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.Body
import com.mcas.core.api.ContainerInput
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.McasJson
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.Method
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileMedicationDto
import com.mcas.core.api.Protocol
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.SeenUsualMealInput
import com.mcas.core.api.SymptomDefInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.TagInput
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.api.UsualMealInput
import com.mcas.core.api.VitalInput
import com.mcas.core.api.badRequest
import com.mcas.core.service.DayService
import com.mcas.core.service.EntryService
import com.mcas.core.service.EveningService
import com.mcas.core.service.FindingsService
import com.mcas.core.service.Operations
import com.mcas.core.service.Params
import com.mcas.core.service.ProfileService
import com.mcas.core.service.ScheduleService
import com.mcas.core.service.TrialService
import com.mcas.core.service.VitalService
import com.mcas.core.service.WriteContext
import com.mcas.core.store.RowStore
import com.mcas.core.store.Seeds
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Tables
import com.mcas.core.store.ValueException
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.core.store.string
import com.mcas.core.store.toMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TODAY = "2026-11-20"
private const val YESTERDAY = "2026-11-19"
private const val DEVICE_SOURCE = "device:contract"

/**
 * The client scenario of the server's golden test, played directly on core's [Operations] instead of over HTTP: a
 * device that merges its edits and the web app that does not, on a fixed clock with fixed ids – creates and their
 * repeats, merges with and without conflicts, check-in, catalogues with `in_use`, reaction suspects, deletes, the
 * profile, days and the timeline. Then every endpoint the golden test leaves out, so that nothing the phone answers
 * went untested; [play] fails if [Operations] gains an endpoint the scenario does not call. The transcript holds each
 * answer with its status and conflicts as the server would send them, then change_log and every stored row.
 */
internal class ClientScenario(private val db: SqlDatabase) {
    private enum class Who(val label: String) { DEVICE("device"), WEB("web") }

    /** One answer: the HTTP status the server would send, the error code if refused, the merge conflicts. */
    private class Answer(val status: Int, val error: String?, val conflicts: List<String>, val json: JsonElement?)

    private val zone = ZoneId.of("Europe/Berlin")

    /** The scenario clock: 2026-11-20, 12:00 in Berlin, one second further for each call. */
    private var now = at(TODAY, 12, 0)
    private val store = RowStore({ now })
    private val entries = EntryService(db, store)
    private val schedules = ScheduleService(db, store, entries, zone)
    private val operations = Operations(
        entries = entries,
        days = DayService(db, store, zone) { false },
        profile = ProfileService(db, store, zone),
        vitals = VitalService(db, store, entries, zone),
        schedules = schedules,
        evenings = EveningService(db, store, entries, zone),
        trials = TrialService(db, store, entries, schedules, zone),
        findings = FindingsService(db, zone, { now }),
        clock = { now },
        zone = zone,
    )

    private val text = StringBuilder()
    private var step = 0
    private val revs = HashMap<Pair<String, String>, Long>()
    private val played = HashSet<Endpoint<*, *>>()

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
    private val lessPhase = id(29)
    private val laterPhase = id(30)
    private val sundayPhase = id(31)
    private val probe = id(23)
    private val tingling = id(24)
    private val lateIntake = id(25)
    private val itch = id(26)
    private val standing = id(27)
    private val evening = id(28)
    private val usualBreakfast = id(32)
    private val usualDinner = id(33)
    private val usualTea = id(34)
    private val secondTea = id(35)
    private val riceTrial = id(36)
    private val carafe = id(60)
    private val walkTrial = id(37)
    private val cheeseTrial = id(38)
    private val doseTrial = id(39)

    fun play(): String {
        val rows = db.read { sql -> sql.queryOne("SELECT COUNT(*) FROM change_log") { it.getInt(1) } }
        assertEquals(0, rows, "the scenario needs a migrated database without rows")
        db.write { sql -> Seeds.ensure(sql, store) }

        get(Endpoints.catalog)
        get(Endpoints.profile)

        // Catalogues, created on the phone with its own ids.
        create(Endpoints.containers.create, ContainerInput("Glas", 250, id = glass, createdAt = now))
        create(Endpoints.foods.create, FoodInput("Parmesan", "DAIRY", isHistamineRich = true, id = parmesan, createdAt = now))
        create(Endpoints.foods.create, FoodInput("Reis", "GRAIN", id = rice, createdAt = now))
        create(Endpoints.tags.create, TagInput("Stress", "TRIGGER", id = stress, createdAt = now))
        create(Endpoints.tags.create, TagInput("Flush", "SYMPTOM", symptomDefId = Ids.symptomId("flush"), id = flushTag, createdAt = now))
        create(Endpoints.tags.create, TagInput("Spaziergang", "ACTIVITY", id = walk, createdAt = now))
        create(Endpoints.medications.create, MedicationDefInput("Cetirizin", "mg", 10.0, kind = "H1", id = cetirizine, createdAt = now))
        create(
            Endpoints.medications.create,
            MedicationDefInput("Adrenalin", "mg", 0.3, kind = "EMERGENCY", asNeeded = true, brand = "Pen", id = pen, createdAt = now),
        )

        // Journal entries of two days. A lost answer sent again is the same row; the same id with other data is refused.
        val meal = MealInput(TODAY, at(TODAY, 8, 0), "SMALL", "FRESH", "Frühstück", listOf(rice, parmesan), id = breakfast, createdAt = at(TODAY, 8, 5))
        val first = create(Endpoints.meals.create, meal)
        assertEquals(first.json, create(Endpoints.meals.create, meal).json, "a repeated create answers with the stored row")
        expectError(create(Endpoints.meals.create, meal.copy(comment = "anders")), 409, ErrorCodes.ID_CONFLICT)
        create(Endpoints.meals.create, MealInput(YESTERDAY, at(YESTERDAY, 19, 0), foodIds = listOf(rice), id = dinner, createdAt = at(YESTERDAY, 19, 10)))
        create(Endpoints.drinks.create, DrinkInput(TODAY, at(TODAY, 8, 10), glass, 250, comment = "Wasser", id = water, createdAt = at(TODAY, 8, 10)))
        create(Endpoints.drinks.create, DrinkInput(TODAY, at(TODAY, 9, 30), null, 200, comment = "Tee", id = tea, createdAt = at(TODAY, 9, 31)))
        create(Endpoints.medicationEntries.create, MedicationEntryInput(TODAY, at(TODAY, 9, 0), cetirizine, 10.0, id = intake, createdAt = at(TODAY, 9, 1)))
        create(
            Endpoints.symptomEntries.create,
            SymptomEntryInput(TODAY, at(TODAY, 10, 30), symptomDefId = Ids.symptomId("flush"), severity = 2, durationMin = 45, id = flush, createdAt = at(TODAY, 10, 40)),
        )
        create(
            Endpoints.symptomEntries.create,
            SymptomEntryInput(TODAY, at(TODAY, 10, 45), symptomDefId = Ids.symptomId("throat_tightness"), severity = 3, id = hives, createdAt = at(TODAY, 10, 50)),
        )
        create(Endpoints.episodes.create, EpisodeInput(TODAY, at(TODAY, 10, 20), at(TODAY, 11, 30), 2, listOf(parmesan), id = reaction, createdAt = at(TODAY, 11, 35)))
        create(Endpoints.dayTags.create, DayTagInput(TODAY, stress, id = stressDay, createdAt = at(TODAY, 7, 0)))
        // Logged live: counts as a reaction event.
        create(Endpoints.dayTags.create, DayTagInput(TODAY, flushTag, now, id = flushNow, createdAt = now))
        create(Endpoints.nightEntries.create, NightEntryInput(TODAY, at(TODAY, 3, 10), 150, id = night, createdAt = at(TODAY, 7, 30)))
        create(
            Endpoints.vitals.create,
            VitalInput(TODAY, at(TODAY, 11, 0), "SITTING", heartRate = 96, systolic = 112, diastolic = 70, spo2 = 97, id = pulse, createdAt = at(TODAY, 11, 1)),
        )

        // Check-in: single fields, null clears one.
        patch(TODAY, buildJsonObject {
            put(Protocol.DailyLogFields.ENERGY_LEVEL, 3)
            put(Protocol.DailyLogFields.SYMPTOM_FREE, false)
            put(Protocol.DailyLogFields.COMMENT, "unruhige Nacht")
        })
        patch(TODAY, buildJsonObject {
            put(Protocol.DailyLogFields.COMMENT, JsonNull)
            put(Protocol.DailyLogFields.FIRST_DRINK_TIME, at(TODAY, 8, 10))
        })

        // Edits on both sides: different fields merge, the same field is a conflict the newer edit wins.
        val drink = DrinkInput(TODAY, at(TODAY, 8, 10), glass, 250, comment = "Wasser")
        val base = rev("drink_entries", water)
        update(Who.WEB, Endpoints.drinks.update, water, drink.copy(volumeMl = 300, baseRev = base))
        update(Who.DEVICE, Endpoints.drinks.update, water, drink.copy(comment = "Leitungswasser", baseRev = base), editedAt = now - 500)
        val merged = rev("drink_entries", water)
        update(Who.WEB, Endpoints.drinks.update, water, drink.copy(volumeMl = 400, comment = "Leitungswasser", baseRev = merged))
        expectConflicts(
            update(Who.DEVICE, Endpoints.drinks.update, water, drink.copy(volumeMl = 350, comment = "Leitungswasser", baseRev = merged), editedAt = now + 200),
            "volumeMl",
        )
        // The web app never merges: a stale base is refused.
        expectError(update(Who.WEB, Endpoints.drinks.update, water, drink.copy(volumeMl = 500, baseRev = merged)), 409, ErrorCodes.STALE)

        // Suspects of a reaction, edited on both sides.
        val episode = EpisodeInput(TODAY, at(TODAY, 10, 20), at(TODAY, 11, 30), 2, listOf(parmesan))
        val episodeBase = rev("episodes", reaction)
        update(Who.WEB, Endpoints.episodes.update, reaction, episode.copy(suspectedFoodIds = listOf(parmesan, rice), baseRev = episodeBase))
        update(
            Who.DEVICE, Endpoints.episodes.update, reaction,
            episode.copy(suspectedTagIds = listOf(stress), comment = "nach dem Frühstück", baseRev = episodeBase),
        )

        // Catalogue rules: in use → refused, archive instead; unused → deleted, a repeat changes nothing.
        expectError(delete(Endpoints.foods.delete, parmesan, rev("food_items", parmesan)), 409, ErrorCodes.IN_USE)
        update(
            Who.DEVICE, Endpoints.foods.update, parmesan,
            FoodInput("Parmesan", "DAIRY", isHistamineRich = true, isActive = false, baseRev = rev("food_items", parmesan)),
        )
        val walkRev = rev("tags", walk)
        delete(Endpoints.tags.delete, walk, walkRev)
        delete(Endpoints.tags.delete, walk, walkRev)
        create(Endpoints.foods.create, FoodInput("Tomate", "VEGETABLE", id = tomato, createdAt = now))
        delete(Endpoints.foods.delete, tomato, rev("food_items", tomato))
        expectError(create(Endpoints.foods.create, FoodInput("Tomate", "VEGETABLE", id = tomato, createdAt = now)), 409, ErrorCodes.DELETED)

        // A delete wins over a newer change and says so.
        val teaBase = rev("drink_entries", tea)
        update(Who.WEB, Endpoints.drinks.update, tea, DrinkInput(TODAY, at(TODAY, 9, 30), null, 300, comment = "Tee", baseRev = teaBase))
        expectConflicts(delete(Endpoints.drinks.delete, tea, teaBase), Protocol.DELETED_AFTER_CHANGE)
        delete(Endpoints.drinks.delete, tea, teaBase)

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
        saveProfile(Who.DEVICE, profile, editedAt = now)
        val firstProfile = rev("profile", Ids.PROFILE_ID)
        saveProfile(Who.WEB, profile.copy(notes = "Latexfreie Handschuhe", baseRev = firstProfile))
        saveProfile(Who.DEVICE, profile.copy(bloodType = "A+", baseRev = firstProfile), editedAt = now)
        val secondProfile = rev("profile", Ids.PROFILE_ID)
        saveProfile(Who.WEB, profile.copy(bloodType = "A+", notes = "vom Web", baseRev = secondProfile))
        expectConflicts(saveProfile(Who.DEVICE, profile.copy(bloodType = "A+", notes = "vom Handy", baseRev = secondProfile), editedAt = now + 100), "notes")

        // Regular medication: a phase of the web app that starts to count without entries on the phone, with less for some days.
        val phases = ScheduleInput(cetirizine, "2026-11-01", null, 10.0, 1, rampUpDays = 7, id = phase, createdAt = now)
        call(Who.WEB, Endpoints.schedules.create, phases)
        expectError(create(Endpoints.schedules.create, ScheduleInput(cetirizine, "2026-11-10", id = lessPhase)), 409, ErrorCodes.SCHEDULE_OVERLAP)
        expectError(update(Who.DEVICE, Endpoints.schedules.update, phase, phases.copy(times = listOf("8:00"), baseRev = rev("medication_schedules", phase))), 400, ErrorCodes.VALIDATION)
        update(
            Who.DEVICE, Endpoints.schedules.update, phase,
            phases.copy(times = listOf("22:00", "08:00"), countsFrom = at(YESTERDAY, 7, 0), baseRev = rev("medication_schedules", phase)),
        )
        // A client that does not know the new fields leaves them alone.
        update(Who.WEB, Endpoints.schedules.update, phase, phases.copy(comment = "abends mit Wasser", baseRev = rev("medication_schedules", phase)))
        val less = ScheduleChangeInput(TODAY, 5.0, until = "2026-11-22", baseRev = rev("medication_schedules", phase), newId = lessPhase, returnId = laterPhase)
        val changed = update(Who.DEVICE, Endpoints.changeSchedule, phase, less)
        assertEquals(changed.json, update(Who.DEVICE, Endpoints.changeSchedule, phase, less).json, "a repeated change answers with the phase it made")
        get(Endpoints.scheduleList)

        // Yesterday morning was left out, the evening too – no, it was less. Someone who has not seen that is refused.
        saveIntake(IntakeExceptionInput(cetirizine, YESTERDAY, "08:00", taken = false, baseRev = 0))
        saveIntake(IntakeExceptionInput(cetirizine, YESTERDAY, "22:00", taken = false, baseRev = 0))
        val noted = rev("intake_exceptions", Ids.intakeId(cetirizine, YESTERDAY, "22:00"))
        saveIntake(IntakeExceptionInput(cetirizine, YESTERDAY, "22:00", taken = true, dose = 5.0, baseRev = noted))
        expectError(saveIntake(IntakeExceptionInput(cetirizine, YESTERDAY, "22:00", taken = true, baseRev = noted)), 409, ErrorCodes.STALE)

        // Usual meals, and an evening on which all was as usual but the night. It enters breakfast; dinner is there already,
        // entered by hand. The same answer once more changes nothing.
        create(Endpoints.usualMeals.create, UsualMealInput("Frühstück", "08:00", listOf(rice, parmesan), "SMALL", "FRESH", id = usualBreakfast, createdAt = now))
        create(Endpoints.usualMeals.create, UsualMealInput("Abendessen", "18:00", listOf(rice), id = usualDinner, createdAt = now))
        create(Endpoints.usualMeals.create, UsualMealInput("Tee mit Keks", "16:00", listOf(rice), "SNACK", id = usualTea, createdAt = now))
        expectError(create(Endpoints.usualMeals.create, UsualMealInput("Mittag", "zwölf", listOf(rice), id = secondTea)), 400, ErrorCodes.VALIDATION)
        update(Who.DEVICE, Endpoints.usualMeals.update, usualDinner, UsualMealInput("Abendessen", "18:30", listOf(rice), baseRev = rev("usual_meals", usualDinner)))
        val asUsual = EveningInput(0, 1, 0, listOf(usualBreakfast, usualDinner).map { SeenUsualMealInput(it, rev("usual_meals", it)) }, baseRev = 0)
        val answered = answerEvening(YESTERDAY, asUsual)
        // Somebody else, who has not seen that yet, says something else.
        expectError(answerEvening(YESTERDAY, asUsual.copy(thirst = 1)), 409, ErrorCodes.STALE)
        assertEquals(answered.json, answerEvening(YESTERDAY, asUsual.copy(baseRev = rev("daily_logs", Ids.dailyLogId(YESTERDAY)))).json, "a repeated answer changes nothing")
        expectError(answerEvening(YESTERDAY, asUsual.copy(thirst = 2)), 400, ErrorCodes.VALIDATION)
        // One by itself, at the time it was eaten. Deleted again, the answer leaves it out; only the person makes another.
        update(Who.DEVICE, Endpoints.enterUsualMeal, usualTea, UsualMealEntryInput(YESTERDAY, at(YESTERDAY, 15, 40)))
        val teaTime = Ids.usualMealEntryId(usualTea, YESTERDAY)
        delete(Endpoints.meals.delete, teaTime, rev("meal_entries", teaTime))
        answerEvening(YESTERDAY, asUsual.copy(usualMeals = listOf(SeenUsualMealInput(usualTea)), baseRev = rev("daily_logs", Ids.dailyLogId(YESTERDAY))))
        expectError(update(Who.DEVICE, Endpoints.enterUsualMeal, usualTea, UsualMealEntryInput(YESTERDAY)), 409, ErrorCodes.DELETED)
        update(Who.DEVICE, Endpoints.enterUsualMeal, usualTea, UsualMealEntryInput(YESTERDAY, newId = secondTea))
        // What is eaten most days is in use as long as the usual meal is there; its entries stay when it goes.
        expectError(delete(Endpoints.foods.delete, rice, rev("food_items", rice)), 409, ErrorCodes.IN_USE)

        // What the app reads.
        get(Endpoints.days, query = mapOf("from" to "2026-11-18", "to" to TODAY))
        get(Endpoints.day, path = mapOf("date" to TODAY))
        get(Endpoints.day, path = mapOf("date" to YESTERDAY))
        get(Endpoints.timeline, query = mapOf("from" to at(YESTERDAY, 0, 0).toString(), "to" to at(TODAY, 23, 59).toString()))
        get(Endpoints.episodeList, query = mapOf("from" to "2026-11-01", "to" to TODAY))
        get(Endpoints.profile)
        get(Endpoints.catalog)

        // Beyond the golden test: every other write once, an own symptom, and the reads with their default ranges.
        update(Who.DEVICE, Endpoints.containers.update, glass, ContainerInput("Glas groß", 300, baseRev = rev("containers", glass)))
        expectError(delete(Endpoints.containers.delete, glass, rev("containers", glass)), 409, ErrorCodes.IN_USE)
        update(Who.DEVICE, Endpoints.tags.update, stress, TagInput("Stress", "TRIGGER", color = "#d9480f", baseRev = rev("tags", stress)))
        update(
            Who.DEVICE, Endpoints.medications.update, cetirizine,
            MedicationDefInput("Cetirizin", "mg", 5.0, kind = "H1", baseRev = rev("medication_defs", cetirizine)),
        )
        create(Endpoints.medications.create, MedicationDefInput("Probe", "ml", id = probe, createdAt = now))
        delete(Endpoints.medications.delete, probe, rev("medication_defs", probe))
        create(Endpoints.symptoms.create, SymptomDefInput("Kribbeln", "NEURO", id = tingling, createdAt = now))
        update(Who.DEVICE, Endpoints.symptoms.update, tingling, SymptomDefInput("Kribbeln", "SKIN", baseRev = rev("symptom_defs", tingling)))
        delete(Endpoints.symptoms.delete, tingling, rev("symptom_defs", tingling))
        update(
            Who.DEVICE, Endpoints.meals.update, breakfast,
            MealInput(TODAY, at(TODAY, 8, 0), "SMALL", "LEFTOVER", "Frühstück", listOf(rice), baseRev = rev("meal_entries", breakfast)),
        )
        delete(Endpoints.meals.delete, dinner, rev("meal_entries", dinner))
        update(
            Who.DEVICE, Endpoints.medicationEntries.update, intake,
            MedicationEntryInput(TODAY, at(TODAY, 9, 0), cetirizine, 5.0, baseRev = rev("medication_entries", intake)),
        )
        create(Endpoints.medicationEntries.create, MedicationEntryInput(TODAY, at(TODAY, 11, 50), cetirizine, 5.0, id = lateIntake, createdAt = now))
        delete(Endpoints.medicationEntries.delete, lateIntake, rev("medication_entries", lateIntake))
        update(Who.DEVICE, Endpoints.dayTags.update, stressDay, DayTagInput(TODAY, stress, comment = "Termin", baseRev = rev("day_tags", stressDay)))
        delete(Endpoints.dayTags.delete, stressDay, rev("day_tags", stressDay))
        update(Who.DEVICE, Endpoints.nightEntries.update, night, NightEntryInput(TODAY, at(TODAY, 3, 10), 200, "durstig", baseRev = rev("night_entries", night)))
        delete(Endpoints.nightEntries.delete, night, rev("night_entries", night))
        update(
            Who.DEVICE, Endpoints.symptomEntries.update, hives,
            SymptomEntryInput(
                TODAY, at(TODAY, 10, 45), symptomDefId = Ids.symptomId("throat_tightness"), severity = 3, comment = "kurz",
                baseRev = rev("symptom_entries", hives),
            ),
        )
        create(Endpoints.symptomEntries.create, SymptomEntryInput(TODAY, at(TODAY, 11, 40), symptomDefId = Ids.symptomId("flush"), severity = 1, id = itch, createdAt = now))
        delete(Endpoints.symptomEntries.delete, itch, rev("symptom_entries", itch))
        create(Endpoints.vitals.create, VitalInput(TODAY, at(TODAY, 11, 30), "STANDING", heartRate = 118, id = standing, createdAt = now))
        update(
            Who.DEVICE, Endpoints.vitals.update, pulse,
            VitalInput(TODAY, at(TODAY, 11, 0), "SITTING", heartRate = 92, systolic = 112, diastolic = 70, spo2 = 97, baseRev = rev("vital_entries", pulse)),
        )
        delete(Endpoints.vitals.delete, standing, rev("vital_entries", standing))
        create(Endpoints.episodes.create, EpisodeInput(YESTERDAY, at(YESTERDAY, 20, 0), at(YESTERDAY, 21, 0), 1, id = evening, createdAt = at(YESTERDAY, 21, 5)))
        delete(Endpoints.episodes.delete, evening, rev("episodes", evening))

        // Off until Sunday, the same again after a lost answer, and on again an hour later. What was due meanwhile was left out.
        val stop = ScheduleStopInput(planRev(phase, lessPhase, laterPhase), resumeOn = "2026-11-22", at = at(TODAY, 7, 30), newId = sundayPhase)
        val stopped = update(Who.DEVICE, Endpoints.stopMedication, cetirizine, stop)
        assertEquals(stopped.json, update(Who.DEVICE, Endpoints.stopMedication, cetirizine, stop).json, "a repeated call changes nothing")
        expectError(update(Who.DEVICE, Endpoints.stopMedication, cetirizine, stop.copy(resumeOn = "2026-11-21")), 409, ErrorCodes.STALE)
        update(Who.WEB, Endpoints.resumeMedication, cetirizine, ScheduleResumeInput(planRev(phase, lessPhase, sundayPhase, laterPhase), at = at(TODAY, 8, 30)))
        delete(Endpoints.schedules.delete, laterPhase, rev("medication_schedules", laterPhase))

        delete(Endpoints.usualMeals.delete, usualTea, rev("usual_meals", usualTea))

        // Trials. Rice for some days: there was a reaction soon after it today, so the person has to confirm. Left out today,
        // it is ended the next moment. One that was before is only noted, judged, and its verdict taken over.
        val riceDays = TrialInput("FOOD", foodItemId = rice, startDate = TODAY, endDate = "2026-11-24", amount = "1 Portion", time = "18:00", id = riceTrial, createdAt = now)
        get(Endpoints.trialCheck, query = mapOf("kind" to "FOOD", "foodItemId" to rice, "startDate" to TODAY, "endDate" to "2026-11-24"))
        expectError(create(Endpoints.trials.create, riceDays.copy(start = TrialStartInput())), 409, ErrorCodes.SAFETY_CONFIRMATION_REQUIRED)
        val trying = create(Endpoints.trials.create, riceDays.copy(start = TrialStartInput(safetyConfirmed = true)))
        assertEquals(trying.json, create(Endpoints.trials.create, riceDays.copy(start = TrialStartInput(safetyConfirmed = true))).json, "started once")
        val walks = TrialInput("HABIT", title = "Spazieren", startDate = "2026-11-10", endDate = "2026-11-12", id = walkTrial, createdAt = now)
        expectError(create(Endpoints.trials.create, walks.copy(endDate = TODAY, start = TrialStartInput())), 409, ErrorCodes.TRIAL_OVERLAP)
        expectError(create(Endpoints.trials.create, walks.copy(kind = "FOOD")), 400, ErrorCodes.VALIDATION)
        create(Endpoints.trials.create, walks)
        call(Who.DEVICE, Endpoints.setTrialDay, TrialDayInput(done = false, baseRev = rev("trials", riceTrial)), path = mapOf("id" to riceTrial, "date" to TODAY))
        update(Who.WEB, Endpoints.trials.update, riceTrial, riceDays.copy(comment = "mit Butter", id = null, createdAt = null, baseRev = rev("trials", riceTrial)))
        expectError(update(Who.DEVICE, Endpoints.setTrialVerdict, riceTrial, TrialVerdictInput("TOLERATED", rev("trials", riceTrial))), 400, ErrorCodes.VALIDATION)
        call(Who.DEVICE, Endpoints.endTrial, TrialEndInput(TODAY, rev("trials", riceTrial)), path = mapOf("id" to riceTrial))
        update(Who.DEVICE, Endpoints.setTrialVerdict, walkTrial, TrialVerdictInput("BETTER", rev("trials", walkTrial)))
        create(Endpoints.trials.create, TrialInput("FOOD", foodItemId = parmesan, startDate = "2026-11-01", endDate = "2026-11-03", id = cheeseTrial, createdAt = now))
        expectError(call(Who.DEVICE, Endpoints.applyTrialVerdict, ApplyVerdictInput(rev("food_items", parmesan)), path = mapOf("id" to cheeseTrial)), 409, ErrorCodes.NO_VERDICT)
        update(Who.DEVICE, Endpoints.setTrialVerdict, cheeseTrial, TrialVerdictInput("NOT_TOLERATED", rev("trials", cheeseTrial)))
        call(Who.DEVICE, Endpoints.applyTrialVerdict, ApplyVerdictInput(rev("food_items", parmesan)), path = mapOf("id" to cheeseTrial))
        // Another dose for some days, beside the plan: what is taken regularly cannot be new, and what is not cannot have another one.
        val dose = TrialInput("DOSE", medicationDefId = cetirizine, dose = 20.0, startDate = "2026-11-21", endDate = "2026-11-22", id = doseTrial, createdAt = now, start = TrialStartInput())
        expectError(create(Endpoints.trials.create, dose.copy(kind = "MEDICATION", times = listOf("08:00"), everyDays = 2)), 409, ErrorCodes.TRIAL_PLAN)
        create(Endpoints.trials.create, dose.copy(times = listOf("21:00")))
        get(Endpoints.day, path = mapOf("date" to "2026-11-22"))
        get(Endpoints.trialList)
        get(Endpoints.trialReport, path = mapOf("id" to walkTrial))
        delete(Endpoints.trials.delete, doseTrial, rev("trials", doseTrial))
        // One that nothing was drunk from.
        create(Endpoints.containers.create, ContainerInput("Karaffe", 1_000, id = carafe, createdAt = now))
        delete(Endpoints.containers.delete, carafe, rev("containers", carafe))

        get(Endpoints.days)
        get(Endpoints.episodeList)
        get(Endpoints.triggers)
        get(Endpoints.trigger, path = mapOf("key" to "food:$rice"), query = mapOf("window" to "0-24", "days" to "90"))
        expectError(get(Endpoints.trigger, path = mapOf("key" to "food:$water")), 404, ErrorCodes.NOT_FOUND)
        get(Endpoints.dayAnalysis, query = mapOf("outcome" to "energy"))
        expectError(get(Endpoints.dayAnalysis, query = mapOf("outcome" to "other")), 400, ErrorCodes.VALIDATION)
        get(Endpoints.day, path = mapOf("date" to TODAY))
        get(Endpoints.vitalsReport, query = mapOf("from" to YESTERDAY, "to" to TODAY))
        get(Endpoints.catalog)
        get(Endpoints.history, path = mapOf("table" to "drink_entries", "id" to water))

        val missing = operations.endpoints.filter { it !in played }
        assertTrue(missing.isEmpty(), "the scenario leaves out ${missing.joinToString()}")
        return text.toString() + dump()
    }

    private fun at(date: String, hour: Int, minute: Int): Long =
        LocalDate.parse(date).atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private fun id(n: Int): String = String.format(Locale.ROOT, "00000000-0000-4000-8000-%012d", n)

    /** The rev of a row as a client last saw it in an answer. */
    private fun rev(table: String, rowId: String): Long = revs[table to rowId] ?: error("no rev for $table/$rowId")

    private fun expectError(answer: Answer, status: Int, code: String) =
        assertEquals(status to code, answer.status to answer.error, "answer of step $step")

    private fun expectConflicts(answer: Answer, vararg fields: String) =
        assertEquals(fields.toList(), answer.conflicts, "conflicts of step $step")

    private fun <O> get(endpoint: Endpoint<Unit, O>, path: Map<String, String> = emptyMap(), query: Map<String, String> = emptyMap()) =
        call(Who.DEVICE, endpoint, Unit, path, query)

    private fun <I, O> create(endpoint: Endpoint<I, O>, input: I) = call(Who.DEVICE, endpoint, input)

    private fun <I, O> update(who: Who, endpoint: Endpoint<I, O>, rowId: String, input: I, editedAt: Long? = null) =
        call(who, endpoint, input, path = mapOf("id" to rowId), editedAt = editedAt)

    private fun delete(endpoint: Endpoint<Unit, Unit>, rowId: String, baseRev: Long) =
        call(Who.DEVICE, endpoint, Unit, path = mapOf("id" to rowId), query = mapOf("baseRev" to baseRev.toString()))

    private fun patch(date: String, fields: JsonObject) = call(Who.DEVICE, Endpoints.patchDailyLog, fields, path = mapOf("date" to date))

    private fun answerEvening(date: String, input: EveningInput) = call(Who.DEVICE, Endpoints.evening, input, path = mapOf("date" to date))

    private fun saveProfile(who: Who, input: ProfileInput, editedAt: Long? = null) = call(who, Endpoints.saveProfile, input, editedAt = editedAt)

    private fun saveIntake(input: IntakeExceptionInput) = call(Who.DEVICE, Endpoints.saveIntakeException, input)

    /** What a client sends as the version of a medication's plan: the highest rev of its phases. */
    private fun planRev(vararg phases: String): Long = phases.maxOf { rev("medication_schedules", it) }

    /**
     * Answers one call as the server would, a second after the previous one. Like the app, the device sends its
     * changes (not its creates) with the merge mode and the time of the edit; the web app writes without either.
     */
    private fun <I, O> call(
        who: Who,
        endpoint: Endpoint<I, O>,
        input: I,
        path: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
        editedAt: Long? = null,
    ): Answer {
        now += 1_000
        val context = when {
            who == Who.WEB -> WriteContext(EntryService.SOURCE)
            endpoint.method == Method.GET || endpoint.method == Method.POST -> WriteContext(DEVICE_SOURCE)
            else -> WriteContext(DEVICE_SOURCE, merge = true, clientEditedAt = editedAt ?: now, clientTime = now)
        }
        val params = object : Params {
            override fun path(name: String): String = path[name] ?: badRequest(ErrorCodes.VALIDATION, "missing path parameter $name")

            override fun query(name: String): String? = query[name]
        }
        val target = endpoint.pathWith(*path.toList().toTypedArray()) +
            if (query.isEmpty()) "" else query.entries.joinToString("&", "?") { "${it.key}=${it.value}" }
        step++
        text.append(String.format(Locale.ROOT, "### %02d %s %s %s\n", step, who.label, endpoint.method, target))
        val request = endpoint.request
        if (request is Body.Json) text.append("> ").append(McasJson.encodeToString(request.serializer, input)).append('\n')

        val answer = try {
            val output = WriteContext.within(context) { operations.handle(endpoint, input, params) }
            val response = endpoint.response
            val json = if (response is Body.Json) McasJson.encodeToJsonElement(response.serializer, output) else null
            // Only an answer shows that the endpoint works, not a refusal.
            played += endpoint
            Answer(endpoint.status, null, context.conflicts.distinct(), json)
        } catch (e: ApiException) {
            Answer(e.status, e.code, emptyList(), McasJson.encodeToJsonElement(ErrorDto.serializer(), ErrorDto(e.code, e.message, e.details)))
        } catch (e: ValueException) {
            // As the server answers it (StatusPages).
            Answer(400, ErrorCodes.VALIDATION, emptyList(), McasJson.encodeToJsonElement(ErrorDto.serializer(), ErrorDto(ErrorCodes.VALIDATION, e.message)))
        }
        text.append("< ").append(answer.status)
        if (answer.conflicts.isNotEmpty()) text.append(" conflicts: ").append(answer.conflicts.joinToString(","))
        text.append('\n')
        answer.json?.let { json ->
            text.append(render(json)).append('\n')
            if (answer.error == null) remember(json)
        }
        text.append('\n')
        return answer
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
        "skippedDates" in json -> "trials"
        "volumeMl" in json && "date" in json -> "drink_entries"
        "volumeMl" in json -> "containers"
        "foodIds" in json && "time" in json -> "usual_meals"
        "foodIds" in json -> "meal_entries"
        "suspectedFoodIds" in json -> "episodes"
        "isLiberator" in json -> "food_items"
        "symptomDefId" in json && "category" in json -> "tags"
        "tagId" in json -> "day_tags"
        "unit" in json -> "medication_defs"
        "seedKey" in json -> "symptom_defs"
        "wakeTime" in json -> "night_entries"
        "position" in json -> "vital_entries"
        "severity" in json -> "symptom_entries"
        "startDate" in json -> "medication_schedules"
        // A planned intake is worked out and has no row.
        "scheduleId" in json -> null
        "taken" in json -> "intake_exceptions"
        "medicationDefId" in json -> "medication_entries"
        "energyLevel" in json -> "daily_logs"
        else -> null
    }

    /** change_log in order, then every stored row of the registered tables and the meal foods, ordered by id. */
    private fun dump(): String = db.read { sql ->
        val out = StringBuilder("### change_log\n")
        sql.query("SELECT rev, tbl, rowId, op, source, at, snapshot FROM change_log ORDER BY rev") { c ->
            buildJsonObject {
                put("rev", c.getLong(1))
                put("tbl", c.getString(2))
                put("rowId", c.getString(3))
                put("op", c.getString(4))
                put("source", c.getString(5))
                put("at", c.getLong(6))
                put("snapshot", Json.parseToJsonElement(c.string(7)))
            }
        }.forEach { out.append(it.toString()).append('\n') }
        for (spec in Tables.all.sortedBy { it.name }) {
            out.append("\n### ").append(spec.name).append('\n')
            sql.query("SELECT * FROM ${spec.name} ORDER BY id") { c -> row(c.toMap()) }.forEach { out.append(it.toString()).append('\n') }
        }
        out.append("\n### ").append(Tables.MEAL_FOODS).append('\n')
        sql.query("SELECT * FROM ${Tables.MEAL_FOODS} ORDER BY mealEntryId, foodItemId") { c -> row(c.toMap()) }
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
