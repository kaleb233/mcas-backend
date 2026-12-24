package com.mcas.core.service

import com.mcas.core.api.badRequest
import com.mcas.core.api.conflict
import com.mcas.core.Rules.Profile as Limits
import com.mcas.core.merge.ThreeWayMerge
import com.mcas.core.api.McasJson
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.queryOne
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import com.mcas.core.store.Sql
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDoctorDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ProfileMedicationDto

/**
 * The profile behind report and emergency card: one row with a fixed id. Everything in it is entered by the
 * person (ADR 0008, ADR 0015) – the server never derives a diagnosis, an intolerance or a dose.
 */
class ProfileService(private val db: SqlDatabase, private val store: RowStore, private val zone: ZoneId) {
    fun get(): ProfileDto = db.read { conn -> read(conn) }

    fun read(conn: Sql): ProfileDto =
        store.get(conn, Tables.profile, ID)?.takeUnless { it.deleted }?.toProfileDto() ?: EMPTY

    fun put(input: ProfileInput): ProfileDto {
        var values = values(input)
        return db.write { conn ->
            val context = WriteContext.current
            val current = store.get(conn, Tables.profile, ID)
            val live = current?.takeUnless { it.deleted }
            if (input.baseRev != (live?.rev ?: 0L)) {
                if (!context.merge) conflict("stale", "changed in the meantime, reload")
                // Merge mode (ADR 0018): field by field; the lists are documents and merge as a whole. Base 0 is the
                // empty profile, so the client's untouched empty lists do not count as edits.
                val base = if (input.baseRev == 0L) EMPTY_VALUES else {
                    store.snapshotAt(conn, Tables.profile.name, ID, input.baseRev) ?: conflict("stale", "unknown baseRev, reload")
                }
                val clash = context.clash
                if (clash != null && live != null) {
                    val merged = clash.merge(conn, Tables.profile, base, live, values)
                    values = values.keys.associateWith { merged[it] }
                } else {
                    val result = ThreeWayMerge.merge(base, live?.data.orEmpty(), values, context.editedAt(store.now()), live?.updatedAt ?: 0L)
                    values = values.keys.associateWith { result.merged[it] }
                    context.conflicts += result.conflicts
                }
            }
            if (context.merge && live != null && values.all { (field, value) -> Values.same(value, live.data[field]) }) return@write read(conn)
            // Only newly set links must point to a live medication; a deleted one never makes the profile unsavable.
            // Checked on the list that is saved (after a merge it may be the server's).
            val known = live?.toProfileDto()?.emergencyMeds?.mapNotNull { it.medicationDefId }?.toSet().orEmpty()
            val saved = McasJson.decodeFromJsonElement(ListSerializer(ProfileMedicationDto.serializer()), values["emergencyMeds"] as JsonElement)
            for (id in saved.mapNotNull { it.medicationDefId }.filter { it !in known }) {
                val alive = conn.queryOne("SELECT 1 FROM medication_defs WHERE id = ? AND deleted = 0", id) { true } == true
                if (!alive) badRequest("validation", "medication $id does not exist")
            }
            val now = store.now()
            val base: Row = live?.data ?: mapOf("id" to ID, "createdAt" to (current?.data?.get("createdAt") ?: now))
            val updatedAt = maxOf(now, (current?.updatedAt ?: 0L) + 1)
            val data = Values.complete(Tables.profile, values + mapOf("updatedAt" to updatedAt), base, now)
            store.put(conn, Tables.profile, data, context.source)
            read(conn)
        }
    }

    private fun values(input: ProfileInput): Row {
        val today = Instant.ofEpochMilli(store.now()).atZone(zone).toLocalDate()
        fun pastDate(value: String?, field: String): String? {
            val text = Validation.text(value, field, 10) ?: return null
            val date = Validation.date(text, field)
            if (LocalDate.parse(date).isAfter(today) || date < Limits.EARLIEST_DATE) badRequest("validation", "$field must not be in the future")
            return date
        }
        fun <T> list(items: List<T>, field: String, max: Int, clean: (T) -> T): List<T> {
            if (items.size > max) badRequest("validation", "at most $max $field")
            return items.map(clean)
        }
        val diagnoses = list(input.diagnoses, "diagnoses", Limits.MAX_DIAGNOSES) {
            ProfileDiagnosisDto(
                text = Validation.text(it.text, "diagnoses.text", Limits.DIAGNOSIS_MAX, required = true)!!,
                status = Validation.oneOf(it.status, "diagnoses.status", Limits.DIAGNOSIS_STATUSES)!!,
                since = Validation.text(it.since, "diagnoses.since", Limits.SINCE_MAX),
            )
        }
        val intolerances = list(input.intolerances, "intolerances", Limits.MAX_INTOLERANCES) {
            ProfileIntoleranceDto(
                substance = Validation.text(it.substance, "intolerances.substance", Limits.SUBSTANCE_MAX, required = true)!!,
                kind = Validation.oneOf(it.kind, "intolerances.kind", Limits.INTOLERANCE_KINDS)!!,
                reaction = Validation.text(it.reaction, "intolerances.reaction", Limits.REACTION_MAX),
                severe = it.severe,
            )
        }
        val meds = list(input.emergencyMeds, "emergency medications", Limits.MAX_EMERGENCY_MEDS) {
            ProfileMedicationDto(
                medicationDefId = it.medicationDefId?.takeIf { id -> id.isNotBlank() },
                name = Validation.text(it.name, "emergencyMeds.name", Limits.MEDICATION_MAX, required = true)!!,
                dose = Validation.text(it.dose, "emergencyMeds.dose", Limits.DOSE_MAX),
                instructions = Validation.text(it.instructions, "emergencyMeds.instructions", Limits.INSTRUCTIONS_MAX),
            )
        }
        val contacts = list(input.contacts, "contacts", Limits.MAX_CONTACTS) {
            ProfileContactDto(
                name = Validation.text(it.name, "contacts.name", Limits.PERSON_MAX, required = true)!!,
                relation = Validation.text(it.relation, "contacts.relation", Limits.RELATION_MAX),
                phone = Validation.text(it.phone, "contacts.phone", Limits.PHONE_MAX, required = true)!!,
            )
        }
        val doctors = list(input.doctors, "doctors", Limits.MAX_DOCTORS) {
            ProfileDoctorDto(
                name = Validation.text(it.name, "doctors.name", Limits.PERSON_MAX, required = true)!!,
                specialty = Validation.text(it.specialty, "doctors.specialty", Limits.SPECIALTY_MAX),
                phone = Validation.text(it.phone, "doctors.phone", Limits.PHONE_MAX),
                address = Validation.text(it.address, "doctors.address", Limits.ADDRESS_MAX),
            )
        }
        return mapOf(
            "name" to Validation.text(input.name, "name", Limits.NAME_MAX),
            "birthDate" to pastDate(input.birthDate, "birthDate"),
            "bloodType" to Validation.oneOf(Validation.text(input.bloodType, "bloodType", 3), "bloodType", Limits.BLOOD_TYPES, nullable = true),
            "diagnoses" to encode(ProfileDiagnosisDto.serializer(), diagnoses),
            "intolerances" to encode(ProfileIntoleranceDto.serializer(), intolerances),
            "emergencyMeds" to encode(ProfileMedicationDto.serializer(), meds),
            "contacts" to encode(ProfileContactDto.serializer(), contacts),
            "doctors" to encode(ProfileDoctorDto.serializer(), doctors),
            "emergencyPlan" to Validation.text(input.emergencyPlan, "emergencyPlan", Limits.PLAN_MAX),
            "emergencyPlanAuthor" to Validation.text(input.emergencyPlanAuthor, "emergencyPlanAuthor", Limits.PLAN_AUTHOR_MAX),
            "emergencyPlanDate" to pastDate(input.emergencyPlanDate, "emergencyPlanDate"),
            "anesthesiaNotes" to Validation.text(input.anesthesiaNotes, "anesthesiaNotes", Limits.ANESTHESIA_MAX),
            "notes" to Validation.text(input.notes, "notes", Limits.NOTES_MAX),
        )
    }

    private fun <T> encode(serializer: KSerializer<T>, items: List<T>): JsonElement =
        McasJson.encodeToJsonElement(ListSerializer(serializer), items)

    companion object {
        /** Fixed, so every client writes the same row. */
        val ID: String = com.mcas.core.Ids.PROFILE_ID

        /** The stored values of a profile nobody has filled in yet: the merge base for `baseRev` 0. */
        private val EMPTY_VALUES: Row = mapOf(
            "name" to null, "birthDate" to null, "bloodType" to null,
            "diagnoses" to JsonArray(emptyList()), "intolerances" to JsonArray(emptyList()), "emergencyMeds" to JsonArray(emptyList()),
            "contacts" to JsonArray(emptyList()), "doctors" to JsonArray(emptyList()),
            "emergencyPlan" to null, "emergencyPlanAuthor" to null, "emergencyPlanDate" to null, "anesthesiaNotes" to null, "notes" to null,
        )

        val EMPTY = ProfileDto(
            name = null, birthDate = null, bloodType = null, diagnoses = emptyList(), intolerances = emptyList(),
            emergencyMeds = emptyList(), contacts = emptyList(), doctors = emptyList(), emergencyPlan = null,
            emergencyPlanAuthor = null, emergencyPlanDate = null, anesthesiaNotes = null, notes = null, rev = 0, updatedAt = null,
        )
    }
}

private fun <T> Stored.docs(key: String, serializer: KSerializer<T>): List<T> =
    McasJson.decodeFromJsonElement(ListSerializer(serializer), data[key] as JsonElement)

fun Stored.toProfileDto() = ProfileDto(
    name = data["name"] as String?,
    birthDate = data["birthDate"] as String?,
    bloodType = data["bloodType"] as String?,
    diagnoses = docs("diagnoses", ProfileDiagnosisDto.serializer()),
    intolerances = docs("intolerances", ProfileIntoleranceDto.serializer()),
    emergencyMeds = docs("emergencyMeds", ProfileMedicationDto.serializer()),
    contacts = docs("contacts", ProfileContactDto.serializer()),
    doctors = docs("doctors", ProfileDoctorDto.serializer()),
    emergencyPlan = data["emergencyPlan"] as String?,
    emergencyPlanAuthor = data["emergencyPlanAuthor"] as String?,
    emergencyPlanDate = data["emergencyPlanDate"] as String?,
    anesthesiaNotes = data["anesthesiaNotes"] as String?,
    notes = data["notes"] as String?,
    rev = rev,
    updatedAt = updatedAt,
)
