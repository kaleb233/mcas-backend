package com.mcas.server.api

import com.mcas.core.service.EntryService
import com.mcas.core.service.Validation
import com.mcas.core.service.toLabResultDto
import com.mcas.core.service.toLabTestDto
import com.mcas.core.api.badRequest
import com.mcas.server.analysis.LabReport
import com.mcas.server.db.Database
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Tables
import java.time.ZoneId
import com.mcas.core.api.LabReportDto
import com.mcas.core.api.LabResultBatchInput
import com.mcas.core.api.LabResultDto
import com.mcas.core.api.LabResultInput
import com.mcas.core.api.LabTestDto
import com.mcas.core.api.LabTestInput

/** Lab tests (catalogue), lab values and the lab report with the tryptase rule. */
class LabService(
    private val db: Database,
    private val store: RowStore,
    private val entries: EntryService,
    private val zone: ZoneId,
) {
    fun createTest(input: LabTestInput) =
        entries.create(Tables.labTests, testValues(input, builtIn = false), id = input.id, createdAt = input.createdAt) { it.toLabTestDto() }

    fun updateTest(id: String, input: LabTestInput): LabTestDto {
        val builtIn = db.read { conn -> store.get(conn, Tables.labTests, id)?.data?.get("seedKey") != null }
        return entries.update(Tables.labTests, id, input.baseRev, testValues(input, builtIn)) { it.toLabTestDto() }
    }

    fun results(testId: String?, episodeId: String?, from: String?, to: String?): List<LabResultDto> = db.read { conn ->
        val where = StringBuilder("deleted = 0")
        val args = mutableListOf<Any?>()
        testId?.let { where.append(" AND labTestId = ?"); args += it }
        episodeId?.let { where.append(" AND episodeId = ?"); args += it }
        from?.let { where.append(" AND date >= ?"); args += Validation.date(it, "from") }
        to?.let { where.append(" AND date <= ?"); args += Validation.date(it, "to") }
        store.list(conn, Tables.labResults, where.toString(), args, "date, COALESCE(timestamp, 0), rowid").map { it.toLabResultDto() }
    }

    fun createResult(input: LabResultInput) =
        entries.create(Tables.labResults, resultValues(input), id = input.id, createdAt = input.createdAt) { it.toLabResultDto() }

    fun updateResult(id: String, input: LabResultInput) =
        entries.update(Tables.labResults, id, input.baseRev, resultValues(input)) { it.toLabResultDto() }

    /** A whole report in one transaction: either every value is saved or none. */
    fun createBatch(input: LabResultBatchInput): List<LabResultDto> {
        if (input.results.isEmpty()) badRequest("validation", "results must not be empty")
        if (input.results.size > MAX_BATCH) badRequest("validation", "at most $MAX_BATCH values per report")
        val values = input.results.map { it to resultValues(it) }
        return db.write { conn ->
            values.map { (result, row) -> entries.insert(conn, Tables.labResults, row, id = result.id, createdAt = result.createdAt).toLabResultDto() }
        }
    }

    fun report(): LabReportDto = db.read { conn -> LabReport.build(conn, store, zone) }

    private fun testValues(input: LabTestInput, builtIn: Boolean): Row = mapOf(
        "name" to Validation.text(input.name, "name", 100, required = !builtIn),
        "category" to Validation.oneOf(input.category, "category", CATEGORIES),
        "specimen" to Validation.oneOf(input.specimen, "specimen", SPECIMENS),
        "unit" to Validation.text(input.unit, "unit", UNIT_MAX),
        "sortOrder" to input.sortOrder,
        "isActive" to input.isActive,
    )

    private fun resultValues(input: LabResultInput): Row {
        val value = input.value?.also { if (!it.isFinite()) badRequest("validation", "value must be a number") }
        val valueText = Validation.text(input.valueText, "valueText", 200)
        if (value == null && valueText == null) badRequest("validation", "value or valueText is required")
        val comparator = Validation.oneOf(input.comparator, "comparator", COMPARATORS, nullable = true)
        if (comparator != null && value == null) badRequest("validation", "comparator needs a value")
        val refLow = input.refLow?.also { if (!it.isFinite()) badRequest("validation", "refLow must be a number") }
        val refHigh = input.refHigh?.also { if (!it.isFinite()) badRequest("validation", "refHigh must be a number") }
        if (refLow != null && refHigh != null && refLow > refHigh) badRequest("validation", "refLow must not be above refHigh")
        return mapOf(
            "labTestId" to input.labTestId,
            "date" to Validation.date(input.date),
            "timestamp" to input.timestamp?.let { Validation.timestamp(it, "timestamp") },
            "value" to value,
            "comparator" to comparator,
            "valueText" to valueText,
            "unit" to Validation.text(input.unit, "unit", UNIT_MAX),
            "refLow" to refLow,
            "refHigh" to refHigh,
            "refText" to Validation.text(input.refText, "refText", 100),
            "context" to Validation.oneOf(input.context, "context", CONTEXTS),
            "episodeId" to input.episodeId,
            "attachmentId" to input.attachmentId,
            "comment" to Validation.text(input.comment, "comment", COMMENT_MAX),
        )
    }

    companion object {
        val CATEGORIES = setOf("MAST_CELL", "IMMUNE", "INFLAMMATION", "BLOOD_COUNT", "OTHER")
        val SPECIMENS = setOf("SERUM", "PLASMA", "WHOLE_BLOOD", "URINE_24H", "URINE_SPOT", "OTHER")
        val CONTEXTS = setOf("BASELINE", "ACUTE", "ROUTINE")
        val COMPARATORS = setOf("<", "<=", ">", ">=")
        private const val UNIT_MAX = 30
        private const val COMMENT_MAX = 2000
        private const val MAX_BATCH = 100
    }
}
