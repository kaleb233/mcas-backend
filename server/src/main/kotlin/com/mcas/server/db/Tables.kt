package com.mcas.server.db

enum class ColType { TEXT, INT, REAL, BOOL }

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
    /** Exact header of the app's CSV export v1 (including the unused `synced` flag). */
    val appCsvHeader: List<String>,
) {
    val colByName: Map<String, Col> = cols.associateBy { it.name }
    val colNames: List<String> = cols.map { it.name }
    val appColNames: Set<String> = cols.filter { it.inApp }.map { it.name }.toSet()
    val isCatalog: Boolean get() = name in CATALOGS

    companion object {
        val CATALOGS = setOf("containers", "food_items", "tags", "medication_defs")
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

    val tags = TableSpec(
        name = "tags",
        cols = listOf(
            id(), text("name"), text("category", default = "OTHER"), text("color", nullable = true), int("sortOrder", default = 0L),
            bool("isActive", true, inApp = false),
            created(), updated(),
        ),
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
            text("comment", nullable = true), created(), updated(),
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

    /** Mirror tables in foreign-key-safe order (parents first). */
    val all: List<TableSpec> = listOf(
        containers, foodItems, tags, medicationDefs,
        drinkEntries, dailyLogs, mealEntries, dayTags, medicationEntries, nightEntries,
    )

    const val MEAL_FOODS = "meal_food_cross_ref"
    const val FOOD_IDS = "foodIds"

    private val byName = all.associateBy { it.name }

    fun byName(name: String): TableSpec? = byName[name]
}
