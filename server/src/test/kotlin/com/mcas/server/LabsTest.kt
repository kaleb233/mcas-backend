package com.mcas.server

import com.mcas.server.db.sql
import com.mcas.server.analysis.LabReport
import com.mcas.server.analysis.LabUnits
import com.mcas.server.analysis.ReactionWindow
import com.mcas.core.api.EpisodeInput
import com.mcas.core.api.LabReportDto
import com.mcas.core.api.LabResultBatchInput
import com.mcas.core.api.LabResultDto
import com.mcas.core.api.LabResultInput
import com.mcas.core.api.LabTestDto
import com.mcas.core.api.LabTestInput
import com.mcas.core.api.MealInput
import com.mcas.server.db.Seeds
import com.mcas.server.db.Tables
import com.mcas.core.store.exec
import com.mcas.core.store.queryOne
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.math.BigDecimal
import java.nio.file.Files
import java.sql.DriverManager
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LabsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(date: String, time: String) = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()
    private fun dateOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()

    private val tryptaseId = Seeds.labTestId(Seeds.TRYPTASE)
    private val tryptase = LabTestDto(tryptaseId, Seeds.TRYPTASE, null, "MAST_CELL", "SERUM", "µg/l", 10, true, 1, 0, 0)
    private var counter = 0

    private fun value(
        context: String,
        value: Double?,
        time: Long?,
        unit: String? = "µg/l",
        comparator: String? = null,
        episodeId: String? = null,
        valueText: String? = null,
        date: String = dateOf(time!!),
        test: String = tryptaseId,
        refLow: Double? = null,
        refHigh: Double? = null,
    ) = LabResultDto(
        "r${++counter}", test, date, time, value, comparator, valueText, unit, refLow, refHigh, null, context, episodeId,
        null, null, 1, counter.toLong(), counter.toLong(),
    )

    private fun rules(values: List<LabResultDto>, episodes: Map<String, LabReport.EpisodeStart> = emptyMap(), reactions: Map<String, LabReport.ReactionWindows> = emptyMap()) =
        LabReport.tryptaseRules(tryptase, values, episodes, reactions, zone)

    // ---- Catalogue and values ----------------------------------------------------------------

    @Test
    fun `lab seeds are deterministic, localized and never come back after deletion`() = withServices { services, _ ->
        val tests = services.entries.catalog().labTests
        assertEquals(Seeds.labTests.size, tests.size)
        val crp = tests.first { it.seedKey == "crp" }
        assertEquals(Seeds.labTestId("crp"), crp.id)
        assertNull(crp.name)
        assertEquals("mg/l", crp.unit)
        assertEquals(0, services.db.write { Seeds.ensure(it, services.store) })

        services.entries.delete(Tables.labTests, crp.id, crp.rev)
        assertEquals(0, services.db.write { Seeds.ensure(it, services.store) })
        assertTrue(services.entries.catalog().labTests.none { it.seedKey == "crp" })
    }

    @Test
    fun `built-in tests keep a localized name, own tests need one, used tests can only be archived`() = withServices { services, _ ->
        val test = services.entries.catalog().labTests.first { it.seedKey == Seeds.TRYPTASE }
        val renamed = services.labs.updateTest(test.id, LabTestInput(name = "Tryptase (Serum)", category = "MAST_CELL", specimen = "SERUM", unit = "ng/ml", baseRev = test.rev))
        assertEquals("Tryptase (Serum)", renamed.name)
        assertApiError(400, "validation") { services.labs.createTest(LabTestInput(name = null)) }
        assertApiError(400, "validation") { services.labs.createTest(LabTestInput(name = "Vitamin D", category = "VITAMINS")) }
        val own = services.labs.createTest(LabTestInput(name = "Vitamin D", category = "OTHER", specimen = "SERUM", unit = "ng/ml"))
        assertNull(own.seedKey)

        services.labs.createResult(LabResultInput(labTestId = test.id, date = "2026-11-02", value = 5.1, unit = "µg/l"))
        assertApiError(409, "in_use") { services.entries.delete(Tables.labTests, test.id, renamed.rev) }
        val archived = services.labs.updateTest(test.id, LabTestInput(name = null, category = "MAST_CELL", specimen = "SERUM", isActive = false, baseRev = renamed.rev))
        assertEquals(false, archived.isActive)
        services.entries.delete(Tables.labTests, own.id, own.rev)
    }

    @Test
    fun `values are validated and keep unit and reference as on the report`() = withServices { services, _ ->
        val base = LabResultInput(labTestId = tryptaseId, date = "2026-11-02", value = 5.1, unit = "µg/l")
        assertApiError(400, "validation") { services.labs.createResult(base.copy(value = null)) }
        assertApiError(400, "validation") { services.labs.createResult(base.copy(value = null, comparator = "<", valueText = "negativ")) }
        assertApiError(400, "validation") { services.labs.createResult(base.copy(comparator = "~")) }
        assertApiError(400, "validation") { services.labs.createResult(base.copy(refLow = 12.0, refHigh = 3.0)) }
        assertApiError(400, "validation") { services.labs.createResult(base.copy(context = "LATER")) }
        assertApiError(400, "validation") { services.labs.createResult(base.copy(labTestId = "missing")) }
        assertApiError(400, "validation") { services.labs.createResult(base.copy(episodeId = "missing")) }
        assertApiError(400, "validation") { services.labs.createResult(base.copy(date = "02.11.2026")) }

        val saved = services.labs.createResult(base.copy(comparator = "<", value = 1.0, refHigh = 11.4, refText = "< 11,4", unit = "μg/L"))
        assertEquals("μg/L", saved.unit)
        assertEquals("<", saved.comparator)
        assertEquals("< 11,4", saved.refText)
        val text = services.labs.createResult(LabResultInput(labTestId = Seeds.labTestId("kit_d816v"), date = "2026-11-02", valueText = "negativ"))
        assertNull(text.value)
        assertEquals(listOf(saved.id, text.id).sorted(), services.labs.results(null, null, "2026-11-01", "2026-11-03").map { it.id }.sorted())
        assertEquals(1, services.days.detail("2026-11-02").labResults.count { it.id == saved.id })
    }

    @Test
    fun `a report is saved completely or not at all`() = withServices { services, _ ->
        val crp = LabResultInput(labTestId = Seeds.labTestId("crp"), date = "2026-11-02", value = 3.0, unit = "mg/l", refHigh = 5.0)
        val leukocytes = LabResultInput(labTestId = Seeds.labTestId("leukocytes"), date = "2026-11-02", value = 6.2, unit = "G/l")
        assertApiError(400, "validation") { services.labs.createBatch(LabResultBatchInput(listOf(crp, leukocytes.copy(labTestId = "missing")))) }
        assertEquals(0, services.labs.results(null, null, null, null).size)
        assertApiError(400, "validation") { services.labs.createBatch(LabResultBatchInput(emptyList())) }
        val saved = services.labs.createBatch(LabResultBatchInput(listOf(crp, leukocytes)))
        assertEquals(2, saved.size)
        assertEquals(2, services.labs.results(null, null, null, null).size)
    }

    @Test
    fun `deleting a reaction keeps its lab values and only removes the link`() = withServices { services, _ ->
        val start = at("2026-11-02", "10:00")
        val episode = services.entries.createEpisode(EpisodeInput(date = "2026-11-02", startTime = start, grade = 3))
        val acute = services.labs.createResult(
            LabResultInput(labTestId = tryptaseId, date = "2026-11-02", timestamp = start + 3_600_000, value = 9.4, unit = "µg/l", context = "ACUTE", episodeId = episode.id),
        )
        services.entries.delete(Tables.episodes, episode.id, episode.rev)
        val after = services.labs.results(tryptaseId, null, null, null).single()
        assertEquals(acute.id, after.id)
        assertNull(after.episodeId)
    }

    @Test
    fun `lab writes do not change the analysis data version`() = withServices { services, _ ->
        val before = services.db.read { services.analysis.version(it) }
        services.labs.createResult(LabResultInput(labTestId = tryptaseId, date = "2026-11-02", value = 5.1, unit = "µg/l"))
        services.labs.createTest(LabTestInput(name = "Ferritin", unit = "µg/l"))
        assertEquals(before, services.db.read { services.analysis.version(it) })
        services.entries.createMeal(MealInput(date = "2026-11-02", timestamp = at("2026-11-02", "12:00")))
        assertNotEquals(before, services.db.read { services.analysis.version(it) })
    }

    @Test
    fun `restoring an older backup adds the lab seeds it does not have yet`() = withServices { services, dir ->
        val backup = services.backups.create("manual")
        val file = services.backups.resolve(backup.name)
        DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { it.sql.exec("DELETE FROM lab_tests") }
        val upload = Files.copy(file, dir.resolve("older.db"))
        services.backups.restore(upload)
        assertEquals(Seeds.labTests.size, services.entries.catalog().labTests.size)
    }

    // ---- Units -------------------------------------------------------------------------------

    private fun same(a: String, b: String) {
        val x = assertNotNull(LabUnits.parse(a), a)
        assertEquals(x, LabUnits.parse(b), "$a vs $b")
    }

    @Test
    fun `units - identical spellings and prefixes are recognized`() {
        listOf("ng/ml", "ng/mL", "μg/L", "ug/l", "mcg/l", "µg/l").forEach { same("µg/l", it) }
        listOf("/nl", "Tsd/µl", "Tsd./µl", "10^9/l", "10⁹/l", "x10E9/L", "10*9/l", "Gpt/l", "Giga/l", "Mrd/l", "G/L").forEach { same("G/l", it) }
        listOf("/mm³", "/ul", "Zellen/µl").forEach { same("/µl", it) }
        listOf("Mio/µl", "Tpt/l", "10^12/l", "/pl").forEach { same("T/l", it) }
        listOf("U/ml", "IU/ml", "kIU/l", "kIE/l", "IE/ml").forEach { same("kU/l", it) }
        listOf("mU/ml", "IU/l").forEach { same("U/l", it) }
        listOf("µg/g", "mcg/g creatinine", "ng/mg Kreatinin", "µg/gKrea", "µg/g (Krea)").forEach { same("µg/g Krea", it) }
        listOf("ng/g", "pg/mg").forEach { same("pg/mg Krea", it) }
        listOf("ng/24h", "ng/d", "ng/Tag", "ng/24 Std.").forEach { same("ng/24 h", it) }
        assertEquals(LabUnits.PERCENT, LabUnits.parse("% d. Leukozyten")?.dimension)
    }

    @Test
    fun `units - conversions are exact and never cross dimensions`() {
        assertEquals(BigDecimal("8"), LabUnits.convert(0.8, "mg/dl", "mg/l"))
        assertEquals(BigDecimal("5.1"), LabUnits.convert(5.1, "µg/l", "ng/ml"))
        assertEquals(BigDecimal("6.2"), LabUnits.convert(6200.0, "/µl", "G/l"))
        assertEquals(BigDecimal("14.2"), LabUnits.convert(142.0, "g/l", "g/dl"))
        assertEquals(BigDecimal("0.15"), LabUnits.convert(150.0, "ng/l", "ng/ml"))
        listOf(
            "G/l" to "g/l", "nmol/l" to "ng/ml", "µg/mmol Krea" to "µg/g Krea", "HDU/ml" to "U/ml", "mmol/l" to "g/dl",
            "ng/24h" to "ng/ml", "%" to "G/l",
        ).forEach { (a, b) -> assertTrue(!LabUnits.comparable(a, b), "$a must not be comparable with $b") }
        listOf(null, "", "Index", "t/l", "AU/ml", "mg").forEach { assertNull(LabUnits.parse(it), "$it") }
    }

    // ---- Series ------------------------------------------------------------------------------

    @Test
    fun `series convert only within comparable units and flag against the own reference`() {
        val crp = LabTestDto(Seeds.labTestId("crp"), "crp", null, "INFLAMMATION", "SERUM", "mg/l", 10, true, 1, 0, 0)
        val t = at("2026-10-01", "08:00")
        val values = listOf(
            value("ROUTINE", 4.0, t, unit = "mg/l", test = crp.id, refHigh = 5.0),
            value("ROUTINE", 0.8, t + 86_400_000, unit = "mg/dl", test = crp.id, refHigh = 0.5),
            value("ROUTINE", 3.0, t + 2 * 86_400_000, unit = "mg/L", test = crp.id),
            value("ROUTINE", 40.0, t + 3 * 86_400_000, unit = "nmol/l", test = crp.id),
            value("ROUTINE", 1.2, t + 4 * 86_400_000, unit = "Index", test = crp.id),
        )
        val series = LabReport.series(crp, values, zone)
        assertEquals(listOf("mg/l", "nmol/l", "Index"), series.map { it.unit })
        val main = series.first().points
        assertEquals(listOf(4.0, 8.0, 3.0), main.map { it.value })
        assertEquals(listOf(false, true, false), main.map { it.converted })
        assertEquals(5.0, main[1].refHigh)
        assertEquals(listOf(null, "HIGH", null), main.map { it.flag })
        assertEquals("LOW", LabReport.flag(value("ROUTINE", 3.0, t, comparator = "<", refLow = 3.0)))
        assertNull(LabReport.flag(value("ROUTINE", 4.0, t, comparator = "<", refLow = 3.0)))
    }

    // ---- Tryptase rule ------------------------------------------------------------------------

    @Test
    fun `tryptase rule uses at least 1,2 x baseline + 2`() {
        val base = value("BASELINE", 5.0, at("2026-10-01", "08:00"))
        val met = rules(listOf(base, value("ACUTE", 8.0, at("2026-11-02", "11:00")))).single()
        assertEquals(LabReport.MET, met.outcome)
        assertEquals(8.0, met.baseline!!.threshold)
        assertEquals("µg/l", met.unit)
        val notMet = rules(listOf(base, value("ACUTE", 7.9, at("2026-11-02", "11:00"), unit = "ng/ml"))).single()
        assertEquals(LabReport.NOT_MET, notMet.outcome)
        val decimals = rules(listOf(value("BASELINE", 5.1, at("2026-10-01", "08:00")), value("ACUTE", 8.12, at("2026-11-02", "11:00")))).single()
        assertEquals(8.12, decimals.baseline!!.threshold)
        assertEquals(LabReport.MET, decimals.outcome)
    }

    @Test
    fun `values at a limit are treated as ranges`() {
        val time = at("2026-11-02", "11:00")
        fun outcome(baseline: Double, baseComparator: String?, acute: Double, acuteComparator: String?) =
            rules(listOf(value("BASELINE", baseline, at("2026-10-01", "08:00"), comparator = baseComparator), value("ACUTE", acute, time, comparator = acuteComparator))).single().outcome
        assertEquals(LabReport.MET, outcome(1.0, "<", 3.2, null))
        assertEquals(LabReport.UNCLEAR, outcome(1.0, "<", 3.0, null))
        assertEquals(LabReport.NOT_MET, outcome(1.0, "<", 1.9, null))
        assertEquals(LabReport.NOT_MET, outcome(5.0, null, 8.0, "<"))
        assertEquals(LabReport.UNCLEAR, outcome(5.0, null, 7.0, ">"))
        assertEquals(LabReport.MET, outcome(5.0, null, 8.0, ">"))
        assertEquals(LabReport.NOT_MET, outcome(10.0, ">", 14.0, null))
        assertEquals(LabReport.UNCLEAR, outcome(10.0, ">", 20.0, null))
    }

    @Test
    fun `the nearest clean baseline counts and a result that depends on the baseline is flagged`() {
        val acuteTime = at("2026-11-02", "11:00")
        val early = value("BASELINE", 4.0, at("2026-10-03", "08:00"))
        val afterReaction = value("BASELINE", 6.0, at("2026-10-31", "08:00"))
        val windows = mapOf(afterReaction.id to LabReport.ReactionWindows(listOf(ReactionWindow(at("2026-10-30", "18:00"), at("2026-10-30", "22:00"))), emptySet()))
        val acute = value("ACUTE", 8.9, acuteTime)

        val first = rules(listOf(early, afterReaction, acute), reactions = windows).single()
        assertEquals(early.id, first.baseline!!.resultId)
        assertEquals(LabReport.MET, first.outcome)
        val flagged = first.alternatives.single()
        assertTrue(flagged.afterReaction)
        assertEquals(10.0, flagged.hoursAfterReaction)
        assertEquals(LabReport.NOT_MET, flagged.outcome)
        assertTrue("DEPENDS_ON_BASELINE" !in first.notes)

        val later = value("BASELINE", 7.0, at("2026-11-20", "08:00"))
        val second = rules(listOf(early, afterReaction, acute, later), reactions = windows).single()
        assertEquals(later.id, second.baseline!!.resultId)
        assertEquals(LabReport.NOT_MET, second.outcome)
        assertTrue("DEPENDS_ON_BASELINE" in second.notes)

        val onlyFlagged = rules(listOf(afterReaction, acute), reactions = windows).single()
        assertEquals(afterReaction.id, onlyFlagged.baseline!!.resultId)
        assertTrue("BASELINE_AFTER_REACTION" in onlyFlagged.notes)
    }

    @Test
    fun `timing is measured from the start of the linked reaction`() {
        val start = at("2026-11-02", "10:00")
        val episodes = mapOf("e1" to LabReport.EpisodeStart(start))
        val base = value("BASELINE", 5.0, at("2026-10-01", "08:00"))
        fun rule(minutes: Long, acute: Double = 9.0, episode: String? = "e1") =
            rules(listOf(base, value("ACUTE", acute, start + minutes * 60_000, episodeId = episode)), episodes).single()
        assertEquals("EARLY", rule(20).timing)
        assertEquals("OPTIMAL", rule(60).timing)
        assertEquals("OPTIMAL", rule(120).timing)
        assertEquals("WINDOW", rule(180).timing)
        assertEquals(180, rule(180).latencyMin)
        assertEquals("LATE", rule(300).timing)
        assertEquals("BEFORE_ONSET", rule(-10).timing)
        assertEquals("UNKNOWN", rule(60, episode = null).timing)
        assertTrue("OUTSIDE_WINDOW" in rule(300).notes)
        assertTrue("LOW_INFORMATIVE" in rule(20, acute = 6.0).notes)
        assertTrue(rule(60, acute = 6.0).notes.isEmpty())
    }

    @Test
    fun `missing baseline, other units and text results are not evaluated`() {
        val time = at("2026-11-02", "11:00")
        assertEquals(LabReport.NO_BASELINE, rules(listOf(value("ACUTE", 9.0, time))).single().outcome)
        assertEquals(LabReport.UNIT_NOT_COMPARABLE, rules(listOf(value("BASELINE", 40.0, at("2026-10-01", "08:00"), unit = "nmol/l"), value("ACUTE", 9.0, time))).single().outcome)
        assertEquals(LabReport.UNIT_NOT_COMPARABLE, rules(listOf(value("BASELINE", 5.0, at("2026-10-01", "08:00")), value("ACUTE", 90.0, time, unit = "nmol/l"))).single().outcome)
        assertEquals(LabReport.NO_VALUE, rules(listOf(value("ACUTE", null, time, valueText = "hämolytisch"))).single().outcome)
        assertTrue(rules(listOf(value("ROUTINE", 9.0, time))).isEmpty())
    }

    @Test
    fun `the report flags a baseline drawn within 24 h after a reaction`() = withServices { services, _ ->
        val start = at("2026-11-02", "10:00")
        val episode = services.entries.createEpisode(EpisodeInput(date = "2026-11-02", startTime = start, endTime = at("2026-11-02", "12:00"), grade = 3))
        services.labs.createResult(LabResultInput(labTestId = tryptaseId, date = "2026-11-02", timestamp = start + 45 * 60_000, value = 9.4, unit = "µg/l", context = "ACUTE", episodeId = episode.id))
        val soon = services.labs.createResult(LabResultInput(labTestId = tryptaseId, date = "2026-11-03", timestamp = at("2026-11-03", "08:00"), value = 5.0, unit = "ng/ml", context = "BASELINE"))
        val clean = services.labs.createResult(LabResultInput(labTestId = tryptaseId, date = "2026-11-09", value = 5.1, unit = "µg/l", context = "BASELINE"))

        val report = services.labs.report()
        val rule = report.tryptase.single()
        assertEquals(clean.id, rule.baseline!!.resultId)
        assertEquals("OPTIMAL", rule.timing)
        assertEquals(45, rule.latencyMin)
        assertEquals(LabReport.MET, rule.outcome)
        val flagged = rule.alternatives.single { it.resultId == soon.id }
        assertTrue(flagged.afterReaction)
        assertEquals(20.0, flagged.hoursAfterReaction)
        assertEquals(3, report.tests.single { it.labTestId == tryptaseId }.count)
    }

    @Test
    fun `lab api - crud, report and batch over http`() = apiTest { client, _ ->
        val created: LabResultDto = client.post("/api/lab-results") {
            contentType(ContentType.Application.Json)
            setBody(LabResultInput(labTestId = tryptaseId, date = "2026-11-02", value = 5.1, unit = "µg/l", context = "BASELINE"))
        }.body()
        val updated: LabResultDto = client.put("/api/lab-results/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(LabResultInput(labTestId = tryptaseId, date = "2026-11-02", value = 5.2, unit = "µg/l", context = "BASELINE", baseRev = created.rev))
        }.body()
        assertEquals(5.2, updated.value)
        val stale = client.put("/api/lab-results/${created.id}") {
            contentType(ContentType.Application.Json)
            setBody(LabResultInput(labTestId = tryptaseId, date = "2026-11-02", value = 5.3, unit = "µg/l", baseRev = created.rev))
        }
        assertEquals(HttpStatusCode.Conflict, stale.status)

        val batch = client.post("/api/lab-results/batch") {
            contentType(ContentType.Application.Json)
            setBody(LabResultBatchInput(listOf(LabResultInput(labTestId = tryptaseId, date = "2026-11-05", value = 9.0, unit = "µg/l", context = "ACUTE"))))
        }
        assertEquals(HttpStatusCode.Created, batch.status)
        val report: LabReportDto = client.get("/api/labs/report").body()
        assertEquals(LabReport.MET, report.tryptase.single().outcome)
        val listed: List<LabResultDto> = client.get("/api/lab-results?testId=$tryptaseId").body()
        assertEquals(2, listed.size)

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/lab-results/${created.id}?baseRev=${updated.rev}").status)
        val test = client.post("/api/lab-tests") {
            contentType(ContentType.Application.Json)
            setBody(LabTestInput(name = "Ferritin", category = "OTHER", specimen = "SERUM", unit = "µg/l"))
        }
        assertEquals(HttpStatusCode.Created, test.status)
    }

    @Test
    fun `lab writes are logged like every other table`() = withServices { services, _ ->
        services.labs.createResult(LabResultInput(labTestId = tryptaseId, date = "2026-11-02", value = 5.1, unit = "µg/l"))
        val logged = services.db.read { it.queryOne("SELECT COUNT(*) FROM change_log WHERE tbl = 'lab_results'") { rs -> rs.getInt(1) } }
        assertEquals(1, logged)
    }
}
