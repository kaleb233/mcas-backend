package com.mcas.server.api

import com.mcas.server.AppJson
import com.mcas.server.db.Database
import com.mcas.server.db.Ids
import com.mcas.server.db.Row
import com.mcas.server.db.RowStore
import com.mcas.server.db.Seeds
import com.mcas.server.db.Stored
import com.mcas.server.db.Tables
import com.mcas.server.db.Values
import com.mcas.server.db.queryOne
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import java.sql.Connection
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Serializable
data class ProfileDiagnosisDto(
    val text: String,
    /** CONFIRMED or SUSPECTED – as told by the person, printed as "V. a. / suspected". */
    val status: String,
    /** Free text such as "2024" or "03/2025". */
    val since: String?,
)

@Serializable
data class ProfileIntoleranceDto(
    val substance: String,
    /** DRUG, EXCIPIENT, FOOD or OTHER. */
    val kind: String,
    val reaction: String?,
    val severe: Boolean,
)

@Serializable
data class ProfileMedicationDto(
    /** Link to the catalogue; the name is always stored, so the card survives a deleted medication. */
    val medicationDefId: String?,
    val name: String,
    /** As prescribed – never pre-filled from the catalogue's logging default. */
    val dose: String?,
    val instructions: String?,
)

@Serializable
data class ProfileContactDto(val name: String, val relation: String?, val phone: String)

@Serializable
data class ProfileDoctorDto(val name: String, val specialty: String?, val phone: String?, val address: String?)

@Serializable
data class ProfileDto(
    val name: String?,
    val birthDate: String?,
    val bloodType: String?,
    val diagnoses: List<ProfileDiagnosisDto>,
    val intolerances: List<ProfileIntoleranceDto>,
    val emergencyMeds: List<ProfileMedicationDto>,
    val contacts: List<ProfileContactDto>,
    val doctors: List<ProfileDoctorDto>,
    /** Word for word from the doctor's plan. */
    val emergencyPlan: String?,
    val emergencyPlanAuthor: String?,
    val emergencyPlanDate: String?,
    /** Anaesthesia, surgery, contrast media. */
    val anesthesiaNotes: String?,
    val notes: String?,
    /** 0 until the profile was saved once. */
    val rev: Long,
    /** "As of" on card and report; null until saved. */
    val updatedAt: Long?,
)

@Serializable
data class ProfileInput(
    val name: String?,
    val birthDate: String?,
    val bloodType: String?,
    val diagnoses: List<ProfileDiagnosisDto>,
    val intolerances: List<ProfileIntoleranceDto>,
    val emergencyMeds: List<ProfileMedicationDto>,
    val contacts: List<ProfileContactDto>,
    val doctors: List<ProfileDoctorDto>,
    val emergencyPlan: String?,
    val emergencyPlanAuthor: String?,
    val emergencyPlanDate: String?,
    val anesthesiaNotes: String?,
    val notes: String?,
    /** 0 to create the profile. */
    val baseRev: Long,
)

/**
 * The profile behind report and emergency card: one row with a fixed id. Everything in it is entered by the
 * person (ADR 0008, ADR 0015) – the server never derives a diagnosis, an intolerance or a dose.
 */
class ProfileService(private val db: Database, private val store: RowStore, private val zone: ZoneId) {
    fun get(): ProfileDto = db.read { conn -> read(conn) }

    internal fun read(conn: Connection): ProfileDto =
        store.get(conn, Tables.profile, ID)?.takeUnless { it.deleted }?.toProfileDto() ?: EMPTY

    fun put(input: ProfileInput): ProfileDto {
        val values = values(input)
        return db.write { conn ->
            val current = store.get(conn, Tables.profile, ID)
            val live = current?.takeUnless { it.deleted }
            if (input.baseRev != (live?.rev ?: 0L)) conflict("stale", "changed in the meantime, reload")
            // Only newly set links must point to a live medication; a deleted one never makes the profile unsavable.
            val known = live?.toProfileDto()?.emergencyMeds?.mapNotNull { it.medicationDefId }?.toSet().orEmpty()
            for (id in input.emergencyMeds.mapNotNull { it.medicationDefId }.filter { it !in known }) {
                val alive = conn.queryOne("SELECT 1 FROM medication_defs WHERE id = ? AND deleted = 0", id) { true } == true
                if (!alive) badRequest("validation", "medication $id does not exist")
            }
            val now = store.now()
            val base: Row = live?.data ?: mapOf("id" to ID, "createdAt" to (current?.data?.get("createdAt") ?: now))
            val updatedAt = maxOf(now, (current?.updatedAt ?: 0L) + 1)
            val data = Values.complete(Tables.profile, values + mapOf("updatedAt" to updatedAt), base, now)
            store.put(conn, Tables.profile, data, EntryService.SOURCE)
            read(conn)
        }
    }

    private fun values(input: ProfileInput): Row {
        val today = Instant.ofEpochMilli(store.now()).atZone(zone).toLocalDate()
        fun pastDate(value: String?, field: String): String? {
            val text = Validation.text(value, field, 10) ?: return null
            val date = Validation.date(text, field)
            if (LocalDate.parse(date).isAfter(today) || date < "1900-01-01") badRequest("validation", "$field must not be in the future")
            return date
        }
        fun <T> list(items: List<T>, field: String, max: Int, clean: (T) -> T): List<T> {
            if (items.size > max) badRequest("validation", "at most $max $field")
            return items.map(clean)
        }
        val diagnoses = list(input.diagnoses, "diagnoses", MAX_ITEMS) {
            ProfileDiagnosisDto(
                text = Validation.text(it.text, "diagnoses.text", 200, required = true)!!,
                status = Validation.oneOf(it.status, "diagnoses.status", DIAGNOSIS_STATUSES)!!,
                since = Validation.text(it.since, "diagnoses.since", 30),
            )
        }
        val intolerances = list(input.intolerances, "intolerances", MAX_INTOLERANCES) {
            ProfileIntoleranceDto(
                substance = Validation.text(it.substance, "intolerances.substance", 100, required = true)!!,
                kind = Validation.oneOf(it.kind, "intolerances.kind", INTOLERANCE_KINDS)!!,
                reaction = Validation.text(it.reaction, "intolerances.reaction", 200),
                severe = it.severe,
            )
        }
        val meds = list(input.emergencyMeds, "emergency medications", MAX_MEDS) {
            ProfileMedicationDto(
                medicationDefId = it.medicationDefId?.takeIf { id -> id.isNotBlank() },
                name = Validation.text(it.name, "emergencyMeds.name", 100, required = true)!!,
                dose = Validation.text(it.dose, "emergencyMeds.dose", 100),
                instructions = Validation.text(it.instructions, "emergencyMeds.instructions", 500),
            )
        }
        val contacts = list(input.contacts, "contacts", MAX_PEOPLE) {
            ProfileContactDto(
                name = Validation.text(it.name, "contacts.name", 100, required = true)!!,
                relation = Validation.text(it.relation, "contacts.relation", 50),
                phone = Validation.text(it.phone, "contacts.phone", 40, required = true)!!,
            )
        }
        val doctors = list(input.doctors, "doctors", MAX_PEOPLE) {
            ProfileDoctorDto(
                name = Validation.text(it.name, "doctors.name", 100, required = true)!!,
                specialty = Validation.text(it.specialty, "doctors.specialty", 100),
                phone = Validation.text(it.phone, "doctors.phone", 40),
                address = Validation.text(it.address, "doctors.address", 200),
            )
        }
        return mapOf(
            "name" to Validation.text(input.name, "name", 100),
            "birthDate" to pastDate(input.birthDate, "birthDate"),
            "bloodType" to Validation.oneOf(Validation.text(input.bloodType, "bloodType", 3), "bloodType", BLOOD_TYPES, nullable = true),
            "diagnoses" to encode(ProfileDiagnosisDto.serializer(), diagnoses),
            "intolerances" to encode(ProfileIntoleranceDto.serializer(), intolerances),
            "emergencyMeds" to encode(ProfileMedicationDto.serializer(), meds),
            "contacts" to encode(ProfileContactDto.serializer(), contacts),
            "doctors" to encode(ProfileDoctorDto.serializer(), doctors),
            "emergencyPlan" to Validation.text(input.emergencyPlan, "emergencyPlan", 4000),
            "emergencyPlanAuthor" to Validation.text(input.emergencyPlanAuthor, "emergencyPlanAuthor", 100),
            "emergencyPlanDate" to pastDate(input.emergencyPlanDate, "emergencyPlanDate"),
            "anesthesiaNotes" to Validation.text(input.anesthesiaNotes, "anesthesiaNotes", 2000),
            "notes" to Validation.text(input.notes, "notes", 2000),
        )
    }

    private fun <T> encode(serializer: KSerializer<T>, items: List<T>): JsonElement =
        AppJson.encodeToJsonElement(ListSerializer(serializer), items)

    companion object {
        /** Fixed, so every client writes the same row. */
        val ID: String = Ids.uuidV5(Seeds.NAMESPACE, "profile:singleton").toString()
        val DIAGNOSIS_STATUSES = setOf("CONFIRMED", "SUSPECTED")
        val INTOLERANCE_KINDS = setOf("DRUG", "EXCIPIENT", "FOOD", "OTHER")
        val BLOOD_TYPES = setOf("0+", "0-", "A+", "A-", "B+", "B-", "AB+", "AB-")
        private const val MAX_ITEMS = 20
        private const val MAX_INTOLERANCES = 50
        private const val MAX_MEDS = 10
        private const val MAX_PEOPLE = 10

        val EMPTY = ProfileDto(
            name = null, birthDate = null, bloodType = null, diagnoses = emptyList(), intolerances = emptyList(),
            emergencyMeds = emptyList(), contacts = emptyList(), doctors = emptyList(), emergencyPlan = null,
            emergencyPlanAuthor = null, emergencyPlanDate = null, anesthesiaNotes = null, notes = null, rev = 0, updatedAt = null,
        )
    }
}

private fun <T> Stored.docs(key: String, serializer: KSerializer<T>): List<T> =
    AppJson.decodeFromJsonElement(ListSerializer(serializer), data[key] as JsonElement)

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
