package com.mcas.server

import com.mcas.core.Rules
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.ProfileContactDto
import com.mcas.core.api.ProfileDiagnosisDto
import com.mcas.core.api.ProfileDoctorDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.ProfileIntoleranceDto
import com.mcas.core.api.ProfileMedicationDto
import com.mcas.core.service.ProfileService
import com.mcas.server.db.Ids
import com.mcas.core.store.Seeds
import com.mcas.core.store.Tables
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileTest {
    private fun input(baseRev: Long, name: String? = "Alex Beispiel", meds: List<ProfileMedicationDto> = emptyList()) = ProfileInput(
        name = name,
        birthDate = "1990-04-12",
        bloodType = "A+",
        diagnoses = listOf(ProfileDiagnosisDto("Mastzellaktivierungssyndrom (MCAS)", "SUSPECTED", "2025")),
        intolerances = listOf(
            ProfileIntoleranceDto("Tomate", "FOOD", null, false),
            ProfileIntoleranceDto("Codein", "DRUG", "Quaddeln, Atemnot", true),
        ),
        emergencyMeds = meds,
        contacts = listOf(ProfileContactDto("Sam Beispiel", "Partner/in", "+49 170 0000000")),
        doctors = listOf(ProfileDoctorDto("Dr. Muster", "Allergologie", "+49 30 000000", null)),
        emergencyPlan = "Laut Plan der Allergologie vom 03.11.2026.",
        emergencyPlanAuthor = "Dr. Muster",
        emergencyPlanDate = "2026-11-03",
        anesthesiaNotes = "Vor Narkose oder Kontrastmittel Rücksprache mit der Allergologie.",
        notes = null,
        baseRev = baseRev,
    )

    private fun ProfileInput.toList(): List<Any?> =
        listOf(name, birthDate, bloodType, diagnoses, intolerances, emergencyMeds, contacts, doctors, emergencyPlan, emergencyPlanAuthor, emergencyPlanDate, anesthesiaNotes, notes)

    private fun ProfileDto.toList(): List<Any?> =
        listOf(name, birthDate, bloodType, diagnoses, intolerances, emergencyMeds, contacts, doctors, emergencyPlan, emergencyPlanAuthor, emergencyPlanDate, anesthesiaNotes, notes)

    @Test
    fun `one profile with a fixed id, created with baseRev 0 and updated with its rev`() = withServices { services, _ ->
        val empty = services.profile.get()
        assertEquals(0, empty.rev)
        assertNull(empty.updatedAt)
        assertTrue(empty.diagnoses.isEmpty())

        val created = services.profile.put(input(0))
        assertTrue(created.rev > 0)
        assertNotNull(created.updatedAt)
        assertEquals(input(0).toList(), created.toList(), "documents round-trip unchanged")
        assertEquals(Ids.uuidV5(Seeds.NAMESPACE, "profile:singleton").toString(), ProfileService.ID)
        services.db.read { conn ->
            assertEquals(listOf(ProfileService.ID), services.store.list(conn, Tables.profile, "deleted = 0").map { it.id })
        }

        assertApiError(409, "stale") { services.profile.put(input(0, name = "Zweites Profil")) }
        val updated = services.profile.put(input(created.rev, name = "Alex B."))
        assertEquals("Alex B.", updated.name)
        assertTrue(updated.rev > created.rev)
        assertApiError(409, "stale") { services.profile.put(input(created.rev)) }
        assertEquals(updated, services.profile.get())
    }

    @Test
    fun `validation of the profile`() = withServices { services, _ ->
        fun invalid(change: (ProfileInput) -> ProfileInput) = assertApiError(400, "validation") { services.profile.put(change(input(0))) }
        invalid { it.copy(birthDate = "2999-01-01") }
        invalid { it.copy(birthDate = "12.04.1990") }
        invalid { it.copy(bloodType = "C+") }
        invalid { it.copy(diagnoses = listOf(ProfileDiagnosisDto("MCAS", "MAYBE", null))) }
        invalid { it.copy(diagnoses = listOf(ProfileDiagnosisDto(" ", "CONFIRMED", null))) }
        invalid { it.copy(intolerances = listOf(ProfileIntoleranceDto("Codein", "POLLEN", null, true))) }
        invalid { it.copy(contacts = List(Rules.Profile.MAX_CONTACTS + 1) { ProfileContactDto("Kontakt $it", null, "+49 1") }) }
        invalid { it.copy(contacts = listOf(ProfileContactDto("Ohne Nummer", null, ""))) }
        invalid { it.copy(emergencyMeds = listOf(ProfileMedicationDto("missing-id", "Unbekannt", null, null))) }
        invalid { it.copy(emergencyPlan = "x".repeat(Rules.Profile.PLAN_MAX + 1)) }
        invalid { it.copy(diagnoses = List(Rules.Profile.MAX_DIAGNOSES + 1) { ProfileDiagnosisDto("D$it", "CONFIRMED", null) }) }
        invalid { it.copy(intolerances = List(Rules.Profile.MAX_INTOLERANCES + 1) { ProfileIntoleranceDto("S$it", "FOOD", null, false) }) }
        invalid { it.copy(doctors = List(Rules.Profile.MAX_DOCTORS + 1) { ProfileDoctorDto("Dr. $it", null, null, null) }) }
        invalid { it.copy(birthDate = "1899-12-31") }
        invalid { it.copy(name = "x".repeat(Rules.Profile.NAME_MAX + 1)) }
        assertEquals(0, services.profile.get().rev, "nothing was saved")
    }

    @Test
    fun `the limits shared with the clients are accepted exactly`() = withServices { services, _ ->
        val full = input(0).copy(
            name = "  " + "x".repeat(Rules.Profile.NAME_MAX) + "  ",
            birthDate = Rules.Profile.EARLIEST_DATE,
            diagnoses = List(Rules.Profile.MAX_DIAGNOSES) { ProfileDiagnosisDto("d".repeat(Rules.Profile.DIAGNOSIS_MAX), "CONFIRMED", "s".repeat(Rules.Profile.SINCE_MAX)) },
            intolerances = List(Rules.Profile.MAX_INTOLERANCES) { ProfileIntoleranceDto("Stoff $it", "OTHER", "r".repeat(Rules.Profile.REACTION_MAX), false) },
            emergencyMeds = List(Rules.Profile.MAX_EMERGENCY_MEDS) {
                ProfileMedicationDto(null, "m".repeat(Rules.Profile.MEDICATION_MAX), "d".repeat(Rules.Profile.DOSE_MAX), "i".repeat(Rules.Profile.INSTRUCTIONS_MAX))
            },
            contacts = List(Rules.Profile.MAX_CONTACTS) { ProfileContactDto("n".repeat(Rules.Profile.PERSON_MAX), "r".repeat(Rules.Profile.RELATION_MAX), "1".repeat(Rules.Profile.PHONE_MAX)) },
            doctors = List(Rules.Profile.MAX_DOCTORS) {
                ProfileDoctorDto("n".repeat(Rules.Profile.PERSON_MAX), "s".repeat(Rules.Profile.SPECIALTY_MAX), "1".repeat(Rules.Profile.PHONE_MAX), "a".repeat(Rules.Profile.ADDRESS_MAX))
            },
            emergencyPlan = "p".repeat(Rules.Profile.PLAN_MAX),
            emergencyPlanAuthor = "a".repeat(Rules.Profile.PLAN_AUTHOR_MAX),
            anesthesiaNotes = "a".repeat(Rules.Profile.ANESTHESIA_MAX),
            notes = "n".repeat(Rules.Profile.NOTES_MAX),
        )
        val saved = services.profile.put(full)
        assertEquals("x".repeat(Rules.Profile.NAME_MAX), saved.name, "texts count after trimming")
        assertEquals(Rules.Profile.MAX_INTOLERANCES, saved.intolerances.size)
        for (bloodType in Rules.Profile.BLOOD_TYPES) services.profile.put(full.copy(bloodType = bloodType, baseRev = services.profile.get().rev))
        assertEquals(Rules.Profile.BLOOD_TYPES.last(), services.profile.get().bloodType)
    }

    @Test
    fun `a deleted medication does not block saving, the stored name stays`() = withServices { services, _ ->
        val med = services.entries.createMedicationDef(MedicationDefInput(name = "Adrenalin-Autoinjektor", unit = "Stück", kind = "EMERGENCY", asNeeded = true))
        val link = ProfileMedicationDto(med.id, "Adrenalin-Autoinjektor", "0,3 mg", "laut Notfallplan")
        val saved = services.profile.put(input(0, meds = listOf(link)))
        services.entries.delete(Tables.medicationDefs, med.id, med.rev)
        val again = services.profile.put(input(saved.rev, name = "Alex", meds = listOf(link)))
        assertEquals(listOf(link), again.emergencyMeds)
    }

    @Test
    fun `the profile is in the full export and no analysis input`() = withServices { services, _ ->
        val before = services.db.read { services.analysis.version(it, withVitals = true) }
        services.profile.put(input(0))
        assertEquals(before, services.db.read { services.analysis.version(it, withVitals = true) })

        val bytes = ByteArrayOutputStream().also { services.exports.writeFullZip(it) }.toByteArray()
        val names = mutableListOf<String>()
        ZipInputStream(bytes.inputStream()).use { zip -> generateSequence { zip.nextEntry }.forEach { names += it.name } }
        assertTrue("csv/profile.csv" in names, names.toString())
    }

    @Test
    fun `profile api over http`() = apiTest { client, _ ->
        val empty: ProfileDto = client.get("/api/profile").body()
        assertEquals(0, empty.rev)
        val saved: ProfileDto = client.put("/api/profile") {
            contentType(ContentType.Application.Json)
            setBody(input(0))
        }.body()
        assertEquals("Alex Beispiel", saved.name)
        val stale = client.put("/api/profile") {
            contentType(ContentType.Application.Json)
            setBody(input(0))
        }
        assertEquals(HttpStatusCode.Conflict, stale.status)
        val loaded: ProfileDto = client.get("/api/profile").body()
        assertEquals(saved, loaded)
    }
}
