package com.mcas.core.api

import kotlinx.serialization.Serializable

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
