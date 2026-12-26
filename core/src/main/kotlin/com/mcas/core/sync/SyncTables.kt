package com.mcas.core.sync

import com.mcas.core.Ids
import com.mcas.core.SeedCatalog
import com.mcas.core.analysis.Safety
import com.mcas.core.api.Crud
import com.mcas.core.api.Endpoints
import com.mcas.core.api.SyncRowDto
import com.mcas.core.merge.FieldValues
import com.mcas.core.store.ColType
import com.mcas.core.store.Migrations
import com.mcas.core.store.Row
import com.mcas.core.store.Stored
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A row as phone and server compare and send it: its [fields] by the names of the API, and whether it is deleted.
 * A field can be missing when it comes from an older version that does not know it.
 */
class SyncContent(val fields: Row, val deleted: Boolean) {
    /** Whether both say the same. Deleted rows are all alike: what they contained no longer matters. */
    fun sameAs(other: SyncContent, except: Set<String> = emptySet()): Boolean = deleted == other.deleted && (deleted || sameFields(other, except))

    /** [except]: fields that do not matter here. */
    fun sameFields(other: SyncContent, except: Set<String> = emptySet()): Boolean =
        fields.all { (field, value) -> field !in other.fields || field in except || FieldValues.same(value, other.fields[field]) }
}

/**
 * [fields] that say something [about] others and mean nothing without them: they come from the side whose word on those counts.
 * Where phone and server say the same about those, [unite] tells what counts of the two, and nobody is asked. Where those were put
 * together from both, the side counts whose [thing] it is.
 */
class Attached internal constructor(val fields: List<String>, val about: List<String>, val thing: List<String> = about, val unite: (phone: Row, server: Row) -> Row) {
    /** Whether [a] and [b] are the same as far as these fields go, or just the [thing]: a name in other letters is the same name. */
    fun isAbout(a: Row, b: Row, thing: Boolean = false): Boolean =
        (if (thing) this.thing else about).all { FieldValues.same(a[it], b[it]) || a[it] is String && nameKey(a[it]) == nameKey(b[it]) }
}

/**
 * One table that a phone with its own database keeps in step with the server (ADR 0022).
 *
 * @property spec the table on both sides
 * @param together fields that only make sense together, the most telling one first. When both sides changed one of
 *   them, the person chooses between the whole groups – never the name of one medication with the dose of another.
 * @property crud the endpoints whose input a change of the phone is; null for tables with rules of their own
 * @property readOnly fields only the server sets: it sends them but ignores changes to them
 * @property attached fields that say something about others and are never asked about
 * @property tellsApart fields that make two entries of the same name different things if both have one: tablets of
 *   the same substance from two brands
 */
class SyncTable internal constructor(
    val spec: TableSpec,
    together: List<List<String>> = emptyList(),
    val crud: Crud<*, *>? = null,
    val readOnly: Set<String> = emptySet(),
    val attached: List<Attached> = emptyList(),
    private val sameName: ((Row) -> String?)? = null,
    private val tellsApart: List<String> = emptyList(),
) {
    val name: String get() = spec.name

    /** Whether entries of the same name can be the same thing: the catalogues. */
    val hasNames: Boolean get() = sameName != null

    /** The foods of a meal are rows of their own: a field without a column. */
    private val foodsApart = spec === Tables.mealEntries

    private fun isFoodsApart(field: String) = foodsApart && field == Tables.FOOD_IDS

    /** The fields that are synced, by the names of the API. */
    val fields: List<String> = spec.colNames.filter { it !in BOOKKEEPING } + if (foodsApart) listOf(Tables.FOOD_IDS) else emptyList()

    /** All fields of [attached]. */
    val attachedFields: Set<String> = attached.flatMap { it.fields }.toSet()

    /** Lists of ids without order: additions and removals of both sides count. */
    val sets: Set<String> = fields.filter { it !in attachedFields && (isFoodsApart(it) || spec.colByName[it]?.type == ColType.JSON_LIST) }.toSet()

    /** Every field that can be asked about in exactly one group, named after its first field. */
    val groups: Map<String, List<String>> = run {
        val grouped = together.flatten().toSet()
        check((grouped + attachedFields + attached.flatMap { it.about }).all { it in fields }) { "$name: unknown field in $together or $attached" }
        together.associateBy { it.first() } + fields.filter { it !in grouped && it !in attachedFields }.associateWith { listOf(it) }
    }

    /** Of [fields] those with a column in the table. */
    fun columns(fields: Row): Row = if (foodsApart) fields - Tables.FOOD_IDS else fields

    /** The group [field] belongs to; null for a field this version does not know. */
    fun groupOf(field: String): String? = groups.entries.firstOrNull { field in it.value }?.key

    fun content(dto: SyncRowDto): SyncContent = SyncContent(read(dto.data), dto.deleted)

    fun content(stored: Stored): SyncContent = SyncContent(
        fields.associateWith { if (isFoodsApart(it)) stored.foodIds.orEmpty() else stored.data[it] },
        stored.deleted,
    )

    /** The synced fields in [json]; fields this version does not know are left out. */
    fun read(json: JsonObject): Row {
        val out = LinkedHashMap<String, Any?>()
        for (field in fields) if (field in json) out[field] = typed(field, json.getValue(field))
        return out
    }

    fun write(fields: Row): JsonObject = Values.rowToJson(fields)

    private fun typed(field: String, element: JsonElement): Any? {
        if (isFoodsApart(field)) return (element as JsonArray).map { (it as JsonPrimitive).content }.distinct().sorted()
        val col = spec.colByName.getValue(field)
        val value = if (element is JsonNull) null else if (col.type == ColType.JSON) element else Values.fromJson(element)
        return Values.coerce(col, value)
    }

    /** The rows that a row with [fields] points to, as table and id. */
    fun links(fields: Row): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (fk in spec.fks) (fields[fk.column] as? String)?.let { out += fk.refTable to it }
        for ((field, target) in LISTS) (fields[field] as? List<*>)?.forEach { out += target to it.toString() }
        for (medication in profileMedications(fields)) out += Tables.medicationDefs.name to medication
        return out
    }

    /** The [links] that keep an entry in use. The profile's do not: it names its medications itself. */
    fun uses(fields: Row): List<Pair<String, String>> = if (spec === Tables.profile) emptyList() else links(fields)

    /** [fields] with every link to [from] in table [target] pointing to [to] (null: without the link); null when there is none. */
    fun relinked(fields: Row, target: String, from: String, to: String?): Row? {
        val out = LinkedHashMap(fields)
        for (fk in spec.fks) if (fk.refTable == target && out[fk.column] == from) out[fk.column] = to
        for ((field, table) in LISTS) {
            val ids = out[field] as? List<*> ?: continue
            if (table == target && from in ids) out[field] = ids.mapNotNull { if (it == from) to else it.toString() }.distinct().sorted()
        }
        if (spec === Tables.profile && target == Tables.medicationDefs.name && from in profileMedications(fields)) {
            out[EMERGENCY_MEDS] = JsonArray(
                (fields[EMERGENCY_MEDS] as JsonArray).map { item ->
                    val medication = item as JsonObject
                    if (idOf(medication) == from) JsonObject(medication + (MEDICATION_ID to JsonPrimitive(to))) else medication
                },
            )
        }
        return out.takeUnless { it == fields }
    }

    private fun profileMedications(fields: Row): List<String> =
        if (spec !== Tables.profile) emptyList() else (fields[EMERGENCY_MEDS] as? JsonArray).orEmpty().mapNotNull { idOf(it as JsonObject) }

    private fun idOf(medication: JsonObject): String? = (medication[MEDICATION_ID] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

    /**
     * What makes two catalogue entries the same thing for the person, or null when that cannot be said: containers of
     * another volume, medications in another unit and tags of another category are different things.
     */
    fun nameKey(fields: Row): String? = sameName?.invoke(fields)

    /** Whether entries of the same [nameKey] are different things all the same. */
    fun toldApart(a: Row, b: Row): Boolean = tellsApart.any { a[it] != null && b[it] != null && nameKey(a[it]) != nameKey(b[it]) }

    /**
     * Whether both sides compute the id [id] on their own, so each can have the row without knowing of the other's:
     * the daily log of a date, the profile, what was different about a planned intake, a usual meal entered on a day,
     * built-in symptoms.
     */
    fun sharedId(id: String): Boolean = when (spec) {
        Tables.mealEntries -> Ids.isComputed(id)
        Tables.dailyLogs, Tables.profile, Tables.intakeExceptions -> true
        Tables.symptomDefs -> id in SYMPTOM_SEEDS
        else -> false
    }

    /** The id that a row with [fields] must have because it is computed from its links; null for all other rows. */
    fun idFor(fields: Row): String? =
        if (spec !== Tables.intakeExceptions) null else Ids.intakeId(fields["medicationDefId"] as String, fields["date"] as String, fields["time"] as String)

    /**
     * A row nobody has filled in: the past to compare with when phone and server each made their own. What one side
     * left empty takes the other side's value, anything else that differs is asked. Fields that have no "empty" get
     * [ASK].
     */
    val blank: Row by lazy {
        fields.associateWith { field ->
            val col = spec.colByName[field]
            when {
                field == "isActive" || col == null -> ASK
                col.nullable -> null
                col.default != null -> Values.coerce(col, null)
                else -> ASK
            }
        }
    }

    /** The past of a row with a [sharedId] that both sides have without knowing of the other's. */
    fun untouched(id: String): Row {
        val seed = (if (spec === Tables.symptomDefs) SYMPTOM_SEEDS[id] else null) ?: return blank
        return mapOf("seedKey" to seed.key, "name" to null, "organSystem" to seed.organSystem, "sortOrder" to seed.sortOrder.toLong(), "isActive" to true)
    }

    internal companion object {
        private val BOOKKEEPING = setOf("id", "createdAt", "updatedAt")
        private const val EMERGENCY_MEDS = "emergencyMeds"
        private const val MEDICATION_ID = "medicationDefId"

        /** Lists of ids and the table they point to. */
        private val LISTS = mapOf(
            Tables.FOOD_IDS to Tables.foodItems.name,
            "suspectedFoodIds" to Tables.foodItems.name,
            "suspectedTagIds" to Tables.tags.name,
        )

        private val SYMPTOM_SEEDS = SeedCatalog.symptoms.associateBy { Ids.symptomId(it.key) }

        /** Equal to nothing: a field without a common past, where any difference is a question. */
        val ASK = Any()
    }
}

/** Names are the same whatever their case and the spaces around them; null if one of [parts] is missing. */
private fun nameKey(vararg parts: Any?): String? =
    if (parts.any { it == null }) null else parts.joinToString("|") { it.toString().trim().lowercase(Locale.ROOT) }

/** What a trial is about; its dose is no other thing for a doctor. */
private val THING = listOf("kind", "foodItemId", "medicationDefId", "title")

/** What a phone keeps of the server's data (ADR 0022): what the app shows. Entries come before the rows that use them. */
object SyncTables {
    val all: List<SyncTable> = listOf(
        SyncTable(Tables.containers, crud = Endpoints.containers, sameName = { nameKey(it["name"], it["volumeMl"]) }),
        SyncTable(Tables.foodItems, crud = Endpoints.foods, sameName = { nameKey(it["name"]) }),
        SyncTable(Tables.usualMeals, crud = Endpoints.usualMeals),
        SyncTable(Tables.symptomDefs, crud = Endpoints.symptoms, readOnly = setOf("seedKey"), sameName = { nameKey(it["name"]) }),
        SyncTable(
            Tables.tags, crud = Endpoints.tags,
            together = listOf(listOf("category", "symptomDefId")),
            sameName = { nameKey(it["name"], it["category"]) },
        ),
        SyncTable(
            Tables.medicationDefs, crud = Endpoints.medications,
            together = listOf(listOf("unit", "defaultDose"), listOf("brand", "excipients")),
            sameName = { nameKey(it["name"], it["unit"]) }, tellsApart = listOf("brand"),
        ),
        SyncTable(Tables.dailyLogs),
        SyncTable(
            Tables.drinkEntries, crud = Endpoints.drinks,
            together = listOf(listOf("timestamp", "date", "isNight"), listOf("volumeMl", "containerId")),
        ),
        SyncTable(Tables.mealEntries, crud = Endpoints.meals, together = listOf(listOf("timestamp", "date"))),
        SyncTable(Tables.dayTags, crud = Endpoints.dayTags, together = listOf(listOf("timestamp", "date"))),
        SyncTable(
            Tables.medicationEntries, crud = Endpoints.medicationEntries,
            together = listOf(listOf("timestamp", "date"), listOf("medicationDefId", "dose")),
        ),
        SyncTable(Tables.nightEntries, crud = Endpoints.nightEntries, together = listOf(listOf("wakeTime", "date"))),
        SyncTable(Tables.episodes, crud = Endpoints.episodes, together = listOf(listOf("startTime", "endTime", "date"))),
        SyncTable(
            Tables.symptomEntries, crud = Endpoints.symptomEntries,
            together = listOf(listOf("timestamp", "date", "timeApprox"), listOf("symptomDefId", "severity", "durationMin")),
        ),
        SyncTable(
            Tables.medicationSchedules, crud = Endpoints.schedules,
            together = listOf(listOf("startDate", "endDate", "countsFrom", "countsUntil", "paused"), listOf("dose", "times", "timesPerDay", "everyDays")),
        ),
        SyncTable(Tables.intakeExceptions, together = listOf(listOf("taken", "dose"))),
        SyncTable(
            Tables.trials, crud = Endpoints.trials,
            together = listOf(
                listOf("kind", "foodItemId", "medicationDefId", "title", "dose", "times", "everyDays"), listOf("startDate", "endDate", "beginsAt", "endsAt"), listOf("amount", "time"),
            ),
            attached = listOf(
                // A doctor knows of this thing, whatever its dose.
                Attached(listOf(Safety.Confirmation.AT, Safety.Confirmation.FOR), THING) { phone, server ->
                    Safety.Confirmation.fields(listOfNotNull(Safety.Confirmation.of(phone), Safety.Confirmation.of(server)).reduceOrNull(Safety.Confirmation::plus))
                },
                // It does not begin at this moment: whoever gives it another one begins anew. If one side holds it back, it is. With the
                // thing from one side and the beginning from the other, the reason goes with the thing.
                Attached(listOf("held"), THING + listOf("startDate", "beginsAt"), THING) { phone, server -> mapOf("held" to (phone["held"] == true || server["held"] == true)) },
            ),
        ),
        SyncTable(
            Tables.vitalEntries, crud = Endpoints.vitals,
            together = listOf(listOf("timestamp", "date"), listOf("heartRate", "systolic", "diastolic", "spo2", "position")),
        ),
        SyncTable(Tables.profile, together = listOf(listOf("emergencyPlan", "emergencyPlanAuthor", "emergencyPlanDate"))),
    )

    private val byName = all.associateBy { it.name }

    fun byName(name: String): SyncTable? = byName[name]

    /** Changes when a new version of the app keeps more of the server's data: then everything is loaded once more. */
    val signature: String = "${Migrations.LATEST}:" + all.joinToString(",") { it.name }
}
