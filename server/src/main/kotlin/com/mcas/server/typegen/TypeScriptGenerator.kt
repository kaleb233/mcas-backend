package com.mcas.server.typegen

import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.AttachmentInput
import com.mcas.core.api.BackupDto
import com.mcas.core.api.FileCleanupDto
import com.mcas.core.api.FileStatsDto
import com.mcas.core.api.LabReportDto
import com.mcas.core.api.LabResultBatchInput
import com.mcas.core.api.LabResultDto
import com.mcas.core.api.LabResultInput
import com.mcas.core.api.LabTestInput
import com.mcas.core.api.ChallengeDto
import com.mcas.core.api.ChallengeEvaluationDto
import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengePrecheckDto
import com.mcas.core.api.IntakeExceptionDto
import com.mcas.core.api.IntakeExceptionInput
import com.mcas.core.api.ScheduleChangeInput
import com.mcas.core.api.ScheduleResumeInput
import com.mcas.core.api.ScheduleStopInput
import com.mcas.core.api.ScheduleDto
import com.mcas.core.api.ScheduleInput
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.TherapyReportDto
import com.mcas.core.api.CorrelationReportDto
import com.mcas.core.api.DayReportDto
import com.mcas.core.api.FoodStatsDto
import com.mcas.core.api.OverviewDto
import com.mcas.core.api.TriggerDetailDto
import com.mcas.core.api.TriggerReportDto
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ChangeLogDto
import com.mcas.core.api.ContainerInput
import com.mcas.core.api.CredentialsInput
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DaySummaryDto
import com.mcas.core.api.DayTagInput
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.FoodInput
import com.mcas.core.api.ImportReportDto
import com.mcas.core.api.InfoDto
import com.mcas.core.api.MealInput
import com.mcas.core.api.MedicationDefInput
import com.mcas.core.api.MedicationEntryInput
import com.mcas.core.api.NightEntryInput
import com.mcas.core.api.PasswordChangeInput
import com.mcas.core.api.TagInput
import com.mcas.core.api.UserDto
import com.mcas.core.api.SymptomDefInput
import com.mcas.core.api.SymptomEntryInput
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.EpisodeSummaryDto
import com.mcas.core.api.EveningDto
import com.mcas.core.api.EveningInput
import com.mcas.core.api.UsualMealEntryInput
import com.mcas.core.api.UsualMealInput
import com.mcas.core.api.TimelineDto
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialDayInput
import com.mcas.core.api.TrialEndInput
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialInput
import com.mcas.core.api.TrialReportDto
import com.mcas.core.api.TrialStartInput
import com.mcas.core.api.TrialVerdictInput
import com.mcas.core.api.StandTestDto
import com.mcas.core.api.StandTestEvaluationDto
import com.mcas.core.api.StandTestInput
import com.mcas.core.api.StandTestItemDto
import com.mcas.core.api.StandTestPrecheckDto
import com.mcas.core.api.VitalDto
import com.mcas.core.api.VitalInput
import com.mcas.core.api.VitalsReportDto
import com.mcas.core.api.DoctorReportDto
import com.mcas.core.api.ProfileDto
import com.mcas.core.api.ProfileInput
import com.mcas.core.api.DeviceDto
import com.mcas.core.api.ChangeEventDto
import com.mcas.core.api.ReadyEventDto
import com.mcas.core.api.PairInput
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind

/** Every DTO the web app talks to; nested DTOs are picked up automatically. */
val apiTypeRoots: List<KSerializer<*>> = listOf(
    InfoDto.serializer(), UserDto.serializer(), CredentialsInput.serializer(), PasswordChangeInput.serializer(),
    ErrorDto.serializer(), CatalogDto.serializer(), DayDetailDto.serializer(), DaySummaryDto.serializer(),
    ContainerInput.serializer(), FoodInput.serializer(), TagInput.serializer(), MedicationDefInput.serializer(),
    DrinkInput.serializer(), MealInput.serializer(), MedicationEntryInput.serializer(), DayTagInput.serializer(),
    UsualMealInput.serializer(), UsualMealEntryInput.serializer(), EveningInput.serializer(), EveningDto.serializer(),
    TrialInput.serializer(), TrialStartInput.serializer(), TrialEndInput.serializer(), TrialDayInput.serializer(), TrialVerdictInput.serializer(),
    TrialGroupDto.serializer(), TrialReportDto.serializer(), TrialCheckDto.serializer(),
    NightEntryInput.serializer(), ChangeLogDto.serializer(), BackupDto.serializer(), ImportReportDto.serializer(),
    SymptomDefInput.serializer(), SymptomEntryInput.serializer(), EpisodeInput.serializer(), EpisodeSummaryDto.serializer(),
    TimelineDto.serializer(), TriggerReportDto.serializer(), TriggerDetailDto.serializer(), DayReportDto.serializer(),
    CorrelationReportDto.serializer(), FoodStatsDto.serializer(), OverviewDto.serializer(),
    ScheduleDto.serializer(), ScheduleInput.serializer(), ScheduleChangeInput.serializer(), ScheduleSuggestionDto.serializer(),
    ScheduleStopInput.serializer(), ScheduleResumeInput.serializer(), IntakeExceptionDto.serializer(), IntakeExceptionInput.serializer(),
    TherapyReportDto.serializer(), ChallengeDto.serializer(), ChallengeInput.serializer(), ApplyVerdictInput.serializer(),
    ChallengeEvaluationDto.serializer(), ChallengePrecheckDto.serializer(),
    LabTestInput.serializer(), LabResultDto.serializer(), LabResultInput.serializer(), LabResultBatchInput.serializer(),
    LabReportDto.serializer(), AttachmentInput.serializer(), FileStatsDto.serializer(), FileCleanupDto.serializer(),
    VitalDto.serializer(), VitalInput.serializer(), VitalsReportDto.serializer(), StandTestDto.serializer(), StandTestInput.serializer(),
    StandTestItemDto.serializer(), StandTestEvaluationDto.serializer(), StandTestPrecheckDto.serializer(),
    ProfileDto.serializer(), ProfileInput.serializer(), DoctorReportDto.serializer(),
    PairingCodeDto.serializer(), PairInput.serializer(), PairResultDto.serializer(), DeviceDto.serializer(),
    ReadyEventDto.serializer(), ChangeEventDto.serializer(),
)

/** Emits TypeScript interfaces that match the JSON produced by kotlinx.serialization. */
@OptIn(ExperimentalSerializationApi::class)
object TypeScriptGenerator {
    fun generate(roots: List<KSerializer<*>> = apiTypeRoots): String {
        val interfaces = LinkedHashMap<String, String>()

        fun typeName(descriptor: SerialDescriptor): String = descriptor.serialName.removeSuffix("?").substringAfterLast('.')

        fun tsType(descriptor: SerialDescriptor): String {
            val name = descriptor.serialName.removeSuffix("?")
            val base = when {
                name == "kotlinx.serialization.json.JsonObject" -> "Record<string, unknown>"
                name.startsWith("kotlinx.serialization.json.") -> "unknown"
                else -> when (descriptor.kind) {
                    PrimitiveKind.STRING, PrimitiveKind.CHAR -> "string"
                    PrimitiveKind.BOOLEAN -> "boolean"
                    PrimitiveKind.INT, PrimitiveKind.LONG, PrimitiveKind.SHORT, PrimitiveKind.BYTE,
                    PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE -> "number"
                    StructureKind.LIST -> {
                        val element = tsType(descriptor.getElementDescriptor(0))
                        if (element.contains('|')) "($element)[]" else "$element[]"
                    }
                    StructureKind.MAP -> "Record<string, ${tsType(descriptor.getElementDescriptor(1))}>"
                    SerialKind.ENUM -> (0 until descriptor.elementsCount).joinToString(" | ") { "\"${descriptor.getElementName(it)}\"" }
                    StructureKind.CLASS, StructureKind.OBJECT -> {
                        declare(descriptor, interfaces, ::tsType, ::typeName)
                        typeName(descriptor)
                    }
                    is PolymorphicKind -> "unknown"
                    else -> "unknown"
                }
            }
            return if (descriptor.isNullable) "$base | null" else base
        }

        roots.forEach { tsType(it.descriptor) }
        return buildString {
            append("// Generated from the server's Kotlin DTOs (TypeScriptGenerator.kt). Do not edit by hand.\n")
            append("// Regenerate: UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'\n")
            interfaces.values.forEach { append('\n').append(it) }
        }
    }

    private fun declare(
        descriptor: SerialDescriptor,
        interfaces: MutableMap<String, String>,
        tsType: (SerialDescriptor) -> String,
        typeName: (SerialDescriptor) -> String,
    ) {
        val name = typeName(descriptor)
        if (name in interfaces) return
        interfaces[name] = ""
        val body = buildString {
            append("export interface ").append(name).append(" {\n")
            for (i in 0 until descriptor.elementsCount) {
                val optional = if (descriptor.isElementOptional(i)) "?" else ""
                append("  ").append(descriptor.getElementName(i)).append(optional).append(": ")
                    .append(tsType(descriptor.getElementDescriptor(i))).append(";\n")
            }
            append("}\n")
        }
        interfaces[name] = body
    }
}
