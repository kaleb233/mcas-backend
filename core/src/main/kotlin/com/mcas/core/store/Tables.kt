package com.mcas.core.store

import kotlinx.serialization.json.JsonArray

/**
 * JSON_LIST: a set of ids stored as a JSON array in a TEXT column, compared as a set.
 * JSON: an opaque JSON document (kept as a [kotlinx.serialization.json.JsonElement]), compared and merged as one value.
 */
enum class ColType { TEXT, INT, REAL, BOOL, JSON_LIST, JSON }

data class Col(
    val name: String,
    val type: ColType,
    val nullable: Boolean = false,
    val default: Any? = null,
    /** Column exists in the Android app's Room schema v1 (and its CSV export). */
    val inApp: Boolean = true,
)

data class Fk(val column: String, val refTable: String)

class TableSpec(
    val name: String,
    val cols: List<Col>,
    val fks: List<Fk> = emptyList(),
    /** Exact header of the app's CSV export v1 (including the unused `synced` flag); null for server-only tables. */
    val appCsvHeader: List<String>? = null,
) {
    val colByName: Map<String, Col> = cols.associateBy { it.name }
    val colNames: List<String> = cols.map { it.name }
    val appColNames: Set<String> = cols.filter { it.inApp }.map { it.name }.toSet()
    val isCatalog: Boolean get() = name in CATALOGS

    /** Table exists in the Android app's schema v1, i.e. phone backups carry it. */
    val fromApp: Boolean get() = appCsvHeader != null

    companion object {
        val CATALOGS = setOf("containers", "food_items", "tags", "medication_defs", "symptom_defs", "lab_tests")
    }
}

/** Server-side bookkeeping columns present on every mirror table. */
object Meta {
    const val REV = "rev"
    const val DELETED = "deleted"
    const val UPDATED_BY = "updatedBy"
    const val ORIGIN = "origin"
}

object Tables {
    private fun id() = Col("id", ColType.TEXT)
    private fun created() = Col("createdAt", ColType.INT)
    private fun updated() = Col("updatedAt", ColType.INT)
    private fun text(name: String, nullable: Boolean = false, default: Any? = null, inApp: Boolean = true) =
        Col(name, ColType.TEXT, nullable, default, inApp)
    private fun int(name: String, nullable: Boolean = false, default: Any? = null, inApp: Boolean = true) =
        Col(name, ColType.INT, nullable, default, inApp)
    private fun real(name: String, nullable: Boolean = false, inApp: Boolean = true) =
        Col(name, ColType.REAL, nullable, null, inApp)
    private fun bool(name: String, default: Boolean, inApp: Boolean = true) =
        Col(name, ColType.BOOL, false, default, inApp)
    private fun jsonList(name: String) = Col(name, ColType.JSON_LIST, false, emptyList<String>(), inApp = false)
    private fun json(name: String) = Col(name, ColType.JSON, false, JsonArray(emptyList()), inApp = false)

    val containers = TableSpec(
        name = "containers",
        cols = listOf(id(), text("name"), int("volumeMl"), int("sortOrder", default = 0L), bool("isActive", true), created(), updated()),
        appCsvHeader = listOf("id", "name", "volumeMl", "sortOrder", "isActive", "createdAt", "updatedAt", "synced"),
    )

    val foodItems = TableSpec(
        name = "food_items",
        cols = listOf(
            id(), text("name"), bool("isProteinRich", false), bool("isHistamineRich", false), text("category", default = "OTHER"),
            bool("isActive", true, inApp = false),
            int("histamineLevel", nullable = true, inApp = false),
            bool("isLiberator", false, inApp = false),
            bool("isDaoBlocker", false, inApp = false),
            text("tolerance", default = "UNKNOWN", inApp = false),
            text("notes", nullable = true, inApp = false),
            created(), updated(),
        ),
        appCsvHeader = listOf("id", "name", "isProteinRich", "isHistamineRich", "category", "createdAt", "updatedAt", "synced"),
    )

    val symptomDefs = TableSpec(
        name = "symptom_defs",
        cols = listOf(
            id(), text("seedKey", nullable = true, inApp = false), text("name", nullable = true, inApp = false),
            text("organSystem", default = "OTHER", inApp = false), int("sortOrder", default = 0L, inApp = false),
            bool("isActive", true, inApp = false), created(), updated(),
        ),
    )

    val tags = TableSpec(
        name = "tags",
        cols = listOf(
            id(), text("name"), text("category", default = "OTHER"), text("color", nullable = true), int("sortOrder", default = 0L),
            bool("isActive", true, inApp = false),
            text("symptomDefId", nullable = true, inApp = false),
            created(), updated(),
        ),
        fks = listOf(Fk("symptomDefId", "symptom_defs")),
        appCsvHeader = listOf("id", "name", "category", "color", "sortOrder", "createdAt", "updatedAt", "synced"),
    )

    val medicationDefs = TableSpec(
        name = "medication_defs",
        cols = listOf(
            id(), text("name"), text("unit", default = "mg"), real("defaultDose", nullable = true), int("sortOrder", default = 0L), bool("isActive", true),
            text("kind", nullable = true, inApp = false),
            bool("asNeeded", false, inApp = false),
            text("brand", nullable = true, inApp = false),
            text("excipients", nullable = true, inApp = false),
            created(), updated(),
        ),
        appCsvHeader = listOf("id", "name", "unit", "defaultDose", "sortOrder", "isActive", "createdAt", "updatedAt", "synced"),
    )

    val drinkEntries = TableSpec(
        name = "drink_entries",
        cols = listOf(
            id(), text("date"), int("timestamp"), text("containerId", nullable = true), int("volumeMl"), bool("isNight", false),
            text("comment", nullable = true), created(), updated(),
        ),
        fks = listOf(Fk("containerId", "containers")),
        appCsvHeader = listOf("id", "date", "timestamp", "containerId", "volumeMl", "isNight", "comment", "createdAt", "updatedAt", "synced"),
    )

    val dailyLogs = TableSpec(
        name = "daily_logs",
        cols = listOf(
            id(), text("date"), real("weightMorningKg", true), real("weightEveningKg", true), int("energyLevel", true),
            int("sleepStartTime", true), int("firstDrinkTime", true), int("urinVolumeMl", true), real("urinSG", true),
            text("comment", nullable = true),
            Col("symptomFree", ColType.BOOL, nullable = true, inApp = false),
            // The evening answer: -1, 0 or 1 against a usual day (Rules.DAY_RATING).
            int("thirst", nullable = true, inApp = false), int("nightRating", nullable = true, inApp = false),
            int("complaints", nullable = true, inApp = false),
            created(), updated(),
        ),
        appCsvHeader = listOf(
            "id", "date", "weightMorningKg", "weightEveningKg", "energyLevel", "sleepStartTime", "firstDrinkTime",
            "urinVolumeMl", "urinSG", "comment", "createdAt", "updatedAt", "synced",
        ),
    )

    val mealEntries = TableSpec(
        name = "meal_entries",
        cols = listOf(
            id(), text("date"), int("timestamp"), text("size", default = "LARGE"), text("comment", nullable = true),
            text("preparation", nullable = true, inApp = false),
            created(), updated(),
        ),
        appCsvHeader = listOf("id", "date", "timestamp", "size", "comment", "createdAt", "updatedAt", "synced"),
    )

    /** Meals that are much the same most days (ADR 0024); entries made from one get the id [com.mcas.core.Ids.usualMealEntryId]. */
    val usualMeals = TableSpec(
        name = "usual_meals",
        cols = listOf(
            id(), text("name", inApp = false), text("time", inApp = false), jsonList(FOOD_IDS), text("size", default = "LARGE", inApp = false),
            text("preparation", nullable = true, inApp = false), created(), updated(),
        ),
    )

    val dayTags = TableSpec(
        name = "day_tags",
        cols = listOf(
            id(), text("date"), text("tagId"), int("timestamp", nullable = true), text("comment", nullable = true), created(), updated(),
        ),
        fks = listOf(Fk("tagId", "tags")),
        appCsvHeader = listOf("id", "date", "tagId", "timestamp", "comment", "createdAt", "updatedAt", "synced"),
    )

    val medicationEntries = TableSpec(
        name = "medication_entries",
        cols = listOf(
            id(), text("date"), int("timestamp"), text("medicationDefId"), real("dose", true), text("comment", nullable = true),
            created(), updated(),
        ),
        fks = listOf(Fk("medicationDefId", "medication_defs")),
        appCsvHeader = listOf("id", "date", "timestamp", "medicationDefId", "dose", "comment", "createdAt", "updatedAt", "synced"),
    )

    val nightEntries = TableSpec(
        name = "night_entries",
        cols = listOf(
            id(), text("date"), int("wakeTime"), int("drinkVolumeMl", true), text("comment", nullable = true), created(), updated(),
        ),
        appCsvHeader = listOf("id", "date", "wakeTime", "drinkVolumeMl", "comment", "createdAt", "updatedAt", "synced"),
    )

    val episodes = TableSpec(
        name = "episodes",
        cols = listOf(
            id(), text("date"), int("startTime"), int("endTime", nullable = true), int("grade", default = 1L),
            jsonList("suspectedFoodIds"), jsonList("suspectedTagIds"), text("comment", nullable = true),
            created(), updated(),
        ),
    )

    val symptomEntries = TableSpec(
        name = "symptom_entries",
        cols = listOf(
            id(), text("date"), int("timestamp"), bool("timeApprox", false), text("symptomDefId"),
            int("severity", default = 2L), int("durationMin", nullable = true), text("episodeId", nullable = true),
            text("comment", nullable = true), created(), updated(),
        ),
        fks = listOf(Fk("symptomDefId", "symptom_defs"), Fk("episodeId", "episodes")),
    )

    val medicationSchedules = TableSpec(
        name = "medication_schedules",
        cols = listOf(
            id(), text("medicationDefId"), text("startDate"), text("endDate", nullable = true), real("dose", nullable = true),
            int("timesPerDay", nullable = true), int("rampUpDays", nullable = true), text("comment", nullable = true),
            json("times"), int("everyDays", default = 1L), int("countsFrom", default = 0L), int("countsUntil", default = 0L), bool("paused", false),
            created(), updated(),
        ),
        fks = listOf(Fk("medicationDefId", "medication_defs")),
    )

    /** Planned intakes of the standing medication that went differently; the id comes from [com.mcas.core.Ids.intakeId]. */
    val intakeExceptions = TableSpec(
        name = "intake_exceptions",
        cols = listOf(
            id(), text("medicationDefId", inApp = false), text("date", inApp = false), text("time", inApp = false),
            bool("taken", true, inApp = false), real("dose", nullable = true, inApp = false), created(), updated(),
        ),
        fks = listOf(Fk("medicationDefId", "medication_defs")),
    )

    /** Steps reference meals by id inside the JSON document; there is no foreign key for them. */
    val foodChallenges = TableSpec(
        name = "food_challenges",
        cols = listOf(
            id(), text("foodItemId"), text("startDate"), text("status", default = "PLANNED"), int("observationHours", default = 72L),
            json("steps"), text("verdict", nullable = true), int("safetyConfirmedAt", nullable = true), text("comment", nullable = true),
            created(), updated(), jsonList("safetyConfirmedFor"),
        ),
        fks = listOf(Fk("foodItemId", "food_items")),
    )

    /** Something tried for a few days (ADR 0025); [Fk]s and title say what, by its kind. */
    val trials = TableSpec(
        name = "trials",
        cols = listOf(
            id(), text("kind", inApp = false), text("foodItemId", nullable = true, inApp = false), text("medicationDefId", nullable = true, inApp = false),
            text("title", nullable = true, inApp = false), real("dose", nullable = true, inApp = false), json("times"), int("everyDays", default = 1L),
            text("startDate", inApp = false), text("endDate", inApp = false), int("beginsAt", nullable = true, inApp = false), int("endsAt", nullable = true, inApp = false),
            text("amount", nullable = true, inApp = false), text("time", nullable = true, inApp = false), jsonList("skippedDates"),
            text("verdict", nullable = true, inApp = false), int("safetyConfirmedAt", nullable = true, inApp = false), jsonList("safetyConfirmedFor"), bool("held", false, inApp = false),
            text("comment", nullable = true, inApp = false), created(), updated(),
        ),
        fks = listOf(Fk("foodItemId", "food_items"), Fk("medicationDefId", "medication_defs")),
    )

    val labTests = TableSpec(
        name = "lab_tests",
        cols = listOf(
            id(), text("seedKey", nullable = true, inApp = false), text("name", nullable = true, inApp = false),
            text("category", default = "OTHER", inApp = false), text("specimen", default = "OTHER", inApp = false),
            text("unit", nullable = true, inApp = false), int("sortOrder", default = 0L, inApp = false),
            bool("isActive", true, inApp = false), created(), updated(),
        ),
    )

    /** The file itself lives in the file store under [sha256]; the row only describes and links it. */
    val attachments = TableSpec(
        name = "attachments",
        cols = listOf(
            id(), text("kind", default = "DOCUMENT", inApp = false), text("mime", inApp = false), int("sizeBytes", inApp = false),
            text("sha256", inApp = false), text("fileName", inApp = false), text("title", nullable = true, inApp = false),
            text("docType", nullable = true, inApp = false), text("date", inApp = false), int("timestamp", nullable = true, inApp = false),
            text("episodeId", nullable = true, inApp = false), text("challengeId", nullable = true, inApp = false),
            text("comment", nullable = true, inApp = false), created(), updated(),
        ),
        fks = listOf(Fk("episodeId", "episodes"), Fk("challengeId", "food_challenges")),
    )

    val labResults = TableSpec(
        name = "lab_results",
        cols = listOf(
            id(), text("labTestId", inApp = false), text("date", inApp = false), int("timestamp", nullable = true, inApp = false),
            real("value", nullable = true, inApp = false), text("comparator", nullable = true, inApp = false),
            text("valueText", nullable = true, inApp = false), text("unit", nullable = true, inApp = false),
            real("refLow", nullable = true, inApp = false), real("refHigh", nullable = true, inApp = false),
            text("refText", nullable = true, inApp = false), text("context", default = "ROUTINE", inApp = false),
            text("episodeId", nullable = true, inApp = false), text("attachmentId", nullable = true, inApp = false),
            text("comment", nullable = true, inApp = false), created(), updated(),
        ),
        fks = listOf(Fk("labTestId", "lab_tests"), Fk("episodeId", "episodes"), Fk("attachmentId", "attachments")),
    )

    val vitalEntries = TableSpec(
        name = "vital_entries",
        cols = listOf(
            id(), text("date", inApp = false), int("timestamp", inApp = false), text("position", default = "SITTING", inApp = false),
            int("heartRate", nullable = true, inApp = false), int("systolic", nullable = true, inApp = false),
            int("diastolic", nullable = true, inApp = false), int("spo2", nullable = true, inApp = false),
            text("comment", nullable = true, inApp = false), created(), updated(),
        ),
    )

    /** Readings live in one JSON document so a test is saved and edited as a whole and never mixes into resting values. */
    val standTests = TableSpec(
        name = "stand_tests",
        cols = listOf(
            id(), text("date", inApp = false), int("startTime", inApp = false), text("protocol", default = "NASA_LEAN", inApp = false),
            text("mode", default = "MANUAL", inApp = false), text("status", default = "COMPLETED", inApp = false),
            int("abortedAtMinute", nullable = true, inApp = false), text("abortReason", nullable = true, inApp = false),
            json("readings"), text("comment", nullable = true, inApp = false), created(), updated(),
        ),
    )

    /** One row with a fixed id (`ProfileService.ID`); the lists are documents entered by the person. */
    val profile = TableSpec(
        name = "profile",
        cols = listOf(
            id(), text("name", nullable = true, inApp = false), text("birthDate", nullable = true, inApp = false),
            text("bloodType", nullable = true, inApp = false), json("diagnoses"), json("intolerances"), json("emergencyMeds"),
            json("contacts"), json("doctors"), text("emergencyPlan", nullable = true, inApp = false),
            text("emergencyPlanAuthor", nullable = true, inApp = false), text("emergencyPlanDate", nullable = true, inApp = false),
            text("anesthesiaNotes", nullable = true, inApp = false), text("notes", nullable = true, inApp = false), created(), updated(),
        ),
    )

    /** All synced tables in foreign-key-safe order (parents first). */
    val all: List<TableSpec> = listOf(
        containers, foodItems, symptomDefs, tags, medicationDefs, usualMeals,
        drinkEntries, dailyLogs, mealEntries, dayTags, medicationEntries, nightEntries,
        episodes, symptomEntries, medicationSchedules, intakeExceptions, foodChallenges, trials,
        labTests, attachments, labResults,
        vitalEntries, standTests, profile,
    )

    /** Tables that exist in the app's schema v1 – the only ones phone backups can import or replace. */
    val app: List<TableSpec> = all.filter { it.fromApp }

    const val MEAL_FOODS = "meal_food_cross_ref"

    /** The foods of a meal: kept in [MEAL_FOODS] for [mealEntries], in a column of their own for [usualMeals]. */
    const val FOOD_IDS = "foodIds"

    private val byName = all.associateBy { it.name }

    fun byName(name: String): TableSpec? = byName[name]
}
