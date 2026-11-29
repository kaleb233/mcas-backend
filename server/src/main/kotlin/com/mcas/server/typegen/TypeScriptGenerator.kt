package com.mcas.server.typegen

import com.mcas.server.api.ApplyVerdictInput
import com.mcas.server.api.AttachmentInput
import com.mcas.server.api.BackupDto
import com.mcas.server.api.FileCleanupDto
import com.mcas.server.api.FileStatsDto
import com.mcas.server.api.LabReportDto
import com.mcas.server.api.LabResultBatchInput
import com.mcas.server.api.LabResultDto
import com.mcas.server.api.LabResultInput
import com.mcas.server.api.LabTestInput
import com.mcas.server.api.ChallengeDto
import com.mcas.server.api.ChallengeEvaluationDto
import com.mcas.server.api.ChallengeInput
import com.mcas.server.api.ChallengePrecheckDto
import com.mcas.server.api.ScheduleChangeInput
import com.mcas.server.api.ScheduleDto
import com.mcas.server.api.ScheduleInput
import com.mcas.server.api.ScheduleSuggestionDto
import com.mcas.server.api.TherapyReportDto
import com.mcas.server.api.CorrelationReportDto
import com.mcas.server.api.DayReportDto
import com.mcas.server.api.FoodStatsDto
import com.mcas.server.api.OverviewDto
import com.mcas.server.api.TriggerDetailDto
import com.mcas.server.api.TriggerReportDto
import com.mcas.server.api.CatalogDto
import com.mcas.server.api.ChangeLogDto
import com.mcas.server.api.ContainerInput
import com.mcas.server.api.CredentialsInput
import com.mcas.server.api.DayDetailDto
import com.mcas.server.api.DaySummaryDto
import com.mcas.server.api.DayTagInput
import com.mcas.server.api.DrinkInput
import com.mcas.server.api.ErrorDto
import com.mcas.server.api.FoodInput
import com.mcas.server.api.ImportReportDto
import com.mcas.server.api.InfoDto
import com.mcas.server.api.MealInput
import com.mcas.server.api.MedicationDefInput
import com.mcas.server.api.MedicationEntryInput
import com.mcas.server.api.NightEntryInput
import com.mcas.server.api.PasswordChangeInput
import com.mcas.server.api.TagInput
import com.mcas.server.api.UserDto
import com.mcas.server.api.SymptomDefInput
import com.mcas.server.api.SymptomEntryInput
import com.mcas.server.api.EpisodeInput
import com.mcas.server.api.EpisodeSummaryDto
import com.mcas.server.api.TimelineDto
import com.mcas.server.api.StandTestDto
import com.mcas.server.api.StandTestEvaluationDto
import com.mcas.server.api.StandTestInput
import com.mcas.server.api.StandTestItemDto
import com.mcas.server.api.StandTestPrecheckDto
import com.mcas.server.api.VitalDto
import com.mcas.server.api.VitalInput
import com.mcas.server.api.VitalsReportDto
import com.mcas.server.api.DoctorReportDto
import com.mcas.server.api.ProfileDto
import com.mcas.server.api.ProfileInput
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
    NightEntryInput.serializer(), ChangeLogDto.serializer(), BackupDto.serializer(), ImportReportDto.serializer(),
    SymptomDefInput.serializer(), SymptomEntryInput.serializer(), EpisodeInput.serializer(), EpisodeSummaryDto.serializer(),
    TimelineDto.serializer(), TriggerReportDto.serializer(), TriggerDetailDto.serializer(), DayReportDto.serializer(),
    CorrelationReportDto.serializer(), FoodStatsDto.serializer(), OverviewDto.serializer(),
    ScheduleDto.serializer(), ScheduleInput.serializer(), ScheduleChangeInput.serializer(), ScheduleSuggestionDto.serializer(),
    TherapyReportDto.serializer(), ChallengeDto.serializer(), ChallengeInput.serializer(), ApplyVerdictInput.serializer(),
    ChallengeEvaluationDto.serializer(), ChallengePrecheckDto.serializer(),
    LabTestInput.serializer(), LabResultDto.serializer(), LabResultInput.serializer(), LabResultBatchInput.serializer(),
    LabReportDto.serializer(), AttachmentInput.serializer(), FileStatsDto.serializer(), FileCleanupDto.serializer(),
    VitalDto.serializer(), VitalInput.serializer(), VitalsReportDto.serializer(), StandTestDto.serializer(), StandTestInput.serializer(),
    StandTestItemDto.serializer(), StandTestEvaluationDto.serializer(), StandTestPrecheckDto.serializer(),
    ProfileDto.serializer(), ProfileInput.serializer(), DoctorReportDto.serializer(),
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
