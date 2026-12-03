package com.mcas.server.web

import com.mcas.core.store.query
import com.mcas.core.api.API_VERSION
import com.mcas.core.api.Crud
import com.mcas.core.api.Endpoints
import com.mcas.core.api.InfoDto
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import com.mcas.server.Services
import com.mcas.server.analysis.DayOutcome
import com.mcas.core.api.ApiException
import com.mcas.server.api.AttachmentService
import com.mcas.core.service.EntryService
import com.mcas.server.api.UploadParams
import com.mcas.core.service.Validation
import com.mcas.core.api.badRequest
import com.mcas.server.auth.AuthService
import com.mcas.server.auth.DeviceService
import com.mcas.server.auth.PairingQr
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import com.mcas.server.files.FileTypes
import com.mcas.server.importexport.ImportMode
import com.mcas.server.typegen.OpenApiGenerator
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.CookieEncoding
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.http.content.LocalPathContent
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.userAgent
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import com.mcas.core.api.API_REVISION

fun Route.publicRoutes(s: Services) {
    get("/healthz") {
        withContext(Dispatchers.IO) { s.db.read { it.query("SELECT 1") { row -> row.getLong(1) } } }
        call.respondText("ok")
    }

    serve(Endpoints.info) { io { info(s) } }

    serve(Endpoints.openApi) { OpenApiGenerator.document }

    serve(Endpoints.setup) {
        val session = io { s.auth.setup(input.username, input.password, call.request.userAgent()) }
        call.setSessionCookie(s, session.token, session.expiresAt)
        session.user
    }

    serve(Endpoints.login) {
        val clientKey = call.request.origin.remoteHost
        val session = io { s.auth.login(input.username, input.password, clientKey, call.request.userAgent()) }
        call.setSessionCookie(s, session.token, session.expiresAt)
        session.user
    }

    serve(Endpoints.pair) {
        val clientKey = call.request.origin.remoteHost
        val paired = io { s.devices.pair(input.code, input.deviceName, input.platform, input.appVersion, clientKey) }
        PairResultDto(paired.deviceId, paired.token, paired.user, io { info(s) })
    }

    serve(Endpoints.logout) {
        val token = call.request.cookies[AuthService.COOKIE]
        io { s.auth.logout(token) }
        call.response.cookies.append(
            Cookie(AuthService.COOKIE, "", maxAge = 0, path = "/", httpOnly = true, encoding = CookieEncoding.RAW),
        )
    }
}

fun Route.apiRoutes(s: Services) = authenticated(s.auth, s.devices) {
    serve(Endpoints.me) { call.caller.user }

    serve(Endpoints.changePassword) {
        val caller = call.caller
        io { s.auth.changePassword(caller.user.id, input.currentPassword, input.newPassword, caller.sessionToken!!) }
    }

    serve(Endpoints.createPairingCode) {
        val code = io { s.devices.createCode(call.caller.user.id) }
        val url = call.serverUrl(s)
        val link = PairingQr.link(url, code.code)
        PairingCodeDto(DeviceService.formatCode(code.code), code.expiresAt, url, link, PairingQr.matrix(link))
    }
    serve(Endpoints.deviceList) { io { s.devices.list() } }
    serve(Endpoints.revokeDevice) { io { s.devices.revoke(path("id")) } }
    serve(Endpoints.thisDevice) { io { s.devices.get(call.caller.deviceId!!) } }
    serve(Endpoints.unpair) { io { s.devices.revoke(call.caller.deviceId!!) } }

    serve(Endpoints.events) { liveEvents(s) }

    serve(Endpoints.days) {
        val today = LocalDate.now(s.config.zone)
        val to = query("to")?.let { Validation.date(it, "to") } ?: today.toString()
        val from = query("from")?.let { Validation.date(it, "from") } ?: LocalDate.parse(to).minusDays(30).toString()
        io { s.days.summaries(from, to) }
    }
    serve(Endpoints.day) { io { s.days.detail(Validation.date(path("date"))) } }
    serve(Endpoints.patchDailyLog) { io { s.entries.patchDailyLog(path("date"), input) } }

    crud(Endpoints.drinks, Tables.drinkEntries, s.entries, s.entries::createDrink, s.entries::updateDrink)
    crud(Endpoints.meals, Tables.mealEntries, s.entries, s.entries::createMeal, s.entries::updateMeal)
    crud(Endpoints.medicationEntries, Tables.medicationEntries, s.entries, s.entries::createMedicationEntry, s.entries::updateMedicationEntry)
    crud(Endpoints.dayTags, Tables.dayTags, s.entries, s.entries::createDayTag, s.entries::updateDayTag)
    crud(Endpoints.nightEntries, Tables.nightEntries, s.entries, s.entries::createNightEntry, s.entries::updateNightEntry)
    crud(Endpoints.symptomEntries, Tables.symptomEntries, s.entries, s.entries::createSymptomEntry, s.entries::updateSymptomEntry)
    crud(Endpoints.episodes, Tables.episodes, s.entries, s.entries::createEpisode, s.entries::updateEpisode)

    serve(Endpoints.episodeList) {
        val today = LocalDate.now(s.config.zone)
        val to = query("to")?.let { Validation.date(it, "to") } ?: today.toString()
        val from = query("from")?.let { Validation.date(it, "from") } ?: LocalDate.parse(to).minusDays(365).toString()
        io { s.days.episodes(from, to) }
    }

    serve(Endpoints.timeline) {
        val from = query("from")?.toLongOrNull() ?: badRequest("validation", "from (epoch ms) is required")
        val to = query("to")?.toLongOrNull() ?: badRequest("validation", "to (epoch ms) is required")
        io { s.days.timeline(from, to) }
    }

    fun ApiCall<*>.analysisParams() = s.analysis.params(query("from"), query("to"), query("window"), query("sources"), query("minSeverity"), query("days"))
    serve(Endpoints.triggers) { io { s.analysis.triggers(analysisParams()) } }
    serve(Endpoints.trigger) { io { s.analysis.trigger(path("key"), analysisParams()) } }
    serve(Endpoints.dayAnalysis) {
        val outcome = when (query("outcome") ?: "reaction") {
            "reaction" -> DayOutcome.REACTION
            "energy" -> DayOutcome.ENERGY
            else -> badRequest("validation", "outcome must be reaction or energy")
        }
        io { s.analysis.days(analysisParams(), outcome) }
    }
    serve(Endpoints.correlations) { io { s.analysis.correlations(analysisParams()) } }
    serve(Endpoints.foodStats) { io { s.analysis.foods() } }
    serve(Endpoints.therapy) { io { s.analysis.therapy() } }
    serve(Endpoints.overview) { io { s.analysis.overview().copy(activeChallenge = s.challenges.activeSummary()) } }

    serve(Endpoints.challengeList) { io { s.challenges.list() } }
    serve(Endpoints.challengePrecheck) {
        val foodId = query("foodId") ?: badRequest("validation", "foodId is required")
        val startDate = query("startDate") ?: badRequest("validation", "startDate is required")
        io { s.challenges.precheck(foodId, startDate) }
    }
    crud(Endpoints.challenges, Tables.foodChallenges, s.entries, s.challenges::create, s.challenges::update)
    serve(Endpoints.challengeEvaluation) { io { s.challenges.evaluation(path("id")) } }
    serve(Endpoints.applyVerdict) { io { s.challenges.applyVerdict(path("id"), input) } }

    serve(Endpoints.catalog) { io { s.entries.catalog() } }
    crud(Endpoints.containers, Tables.containers, s.entries, s.entries::createContainer, s.entries::updateContainer)
    crud(Endpoints.foods, Tables.foodItems, s.entries, s.entries::createFood, s.entries::updateFood)
    crud(Endpoints.tags, Tables.tags, s.entries, s.entries::createTag, s.entries::updateTag)
    crud(Endpoints.medications, Tables.medicationDefs, s.entries, s.entries::createMedicationDef, s.entries::updateMedicationDef)
    crud(Endpoints.symptoms, Tables.symptomDefs, s.entries, s.entries::createSymptomDef, s.entries::updateSymptomDef)

    serve(Endpoints.scheduleList) { io { s.schedules.list() } }
    serve(Endpoints.scheduleSuggestions) { io { s.schedules.suggestions() } }
    crud(Endpoints.schedules, Tables.medicationSchedules, s.entries, s.schedules::create, s.schedules::update)
    serve(Endpoints.changeSchedule) { io { s.schedules.change(path("id"), input) } }

    crud(Endpoints.labTests, Tables.labTests, s.entries, s.labs::createTest, s.labs::updateTest)
    serve(Endpoints.labResultList) { io { s.labs.results(query("testId"), query("episodeId"), query("from"), query("to")) } }
    serve(Endpoints.labResultBatch) { io { s.labs.createBatch(input) } }
    crud(Endpoints.labResults, Tables.labResults, s.entries, s.labs::createResult, s.labs::updateResult)
    serve(Endpoints.labReport) { io { s.labs.report() } }

    crud(Endpoints.vitals, Tables.vitalEntries, s.entries, s.vitals::create, s.vitals::update)
    serve(Endpoints.vitalsReport) { io { s.vitals.report(query("from"), query("to")) } }
    serve(Endpoints.standTestList) { io { s.standTests.list(query("from"), query("to")) } }
    serve(Endpoints.standTestPrecheck) { io { s.standTests.precheck() } }
    crud(Endpoints.standTests, Tables.standTests, s.entries, s.standTests::create, s.standTests::update)
    serve(Endpoints.standTestEvaluation) { io { s.standTests.evaluation(path("id")) } }

    serve(Endpoints.attachmentList) {
        io { s.attachments.list(query("episodeId"), query("challengeId"), query("date"), query("from"), query("to"), query("kind")) }
    }
    serve(Endpoints.uploadAttachment) {
        val params = UploadParams(
            fileName = query("fileName"),
            kind = query("kind"),
            docType = query("docType"),
            date = query("date"),
            timestamp = query("timestamp")?.let { it.toLongOrNull() ?: badRequest("validation", "timestamp must be epoch ms") },
            episodeId = query("episodeId"),
            challengeId = query("challengeId"),
            id = query("id"),
        )
        val body = call.receiveChannel()
        io { body.toInputStream().use { s.attachments.upload(it, params) } }
    }
    serve(Endpoints.updateAttachment) { io { s.attachments.update(path("id"), input) } }
    serve(Endpoints.deleteAttachment) { io { s.attachments.delete(path("id"), query("baseRev")?.toLongOrNull()) } }
    serve(Endpoints.attachmentContent) {
        val (attachment, path) = io { s.attachments.content(path("id")) }
        val inline = query("download") != "true" && FileTypes.forMime(attachment.mime)?.inline == true
        // Browser PDF viewers break with a sandbox CSP and ignore the others; images and downloads get the strict one.
        call.attributes.put(CspOverride, if (inline && attachment.mime == FileTypes.PDF) "" else FILE_CSP)
        call.response.header(HttpHeaders.ContentDisposition, disposition(inline, attachment.fileName))
        call.sendFile(path, ContentType.parse(attachment.mime), "\"${attachment.sha256}\"")
    }
    serve(Endpoints.attachmentThumbnail) {
        val (attachment, path) = io { s.attachments.thumbnail(path("id")) }
        call.attributes.put(CspOverride, FILE_CSP)
        call.sendFile(path, ContentType.Image.JPEG, "\"thumb-${attachment.sha256}\"")
    }
    serve(Endpoints.fileStats) { io { s.attachments.stats() } }
    serve(Endpoints.fileCleanup) { io { s.attachments.cleanup() } }

    serve(Endpoints.profile) { io { s.profile.get() } }
    serve(Endpoints.saveProfile) { io { s.profile.put(input) } }
    serve(Endpoints.doctorReport) { io { s.reports.doctor(query("from"), query("to")) } }

    serve(Endpoints.history) { io { s.entries.history(path("table"), path("id")) } }

    serve(Endpoints.importFile) {
        val mode = when (query("mode") ?: "merge") {
            "merge" -> ImportMode.MERGE
            "replace" -> ImportMode.REPLACE
            "add" -> ImportMode.ADD
            else -> badRequest("validation", "mode must be merge, replace or add")
        }
        val force = query("force") == "true"
        withUpload(s, call) { file -> io { s.imports.import(file, mode, force) } }
    }

    serve(Endpoints.exportAppCsv) {
        sendGenerated(s, call, "mcas-tracker-${LocalDate.now(s.config.zone)}.zip") { s.exports.writeAppCsvZip(it) }
    }

    serve(Endpoints.exportFull) {
        // Streamed: with photos and documents the archive can be large, so no temporary copy.
        call.attachment("mcas-server-export-${LocalDate.now(s.config.zone)}.zip")
        call.respondOutputStream(ContentType.Application.Zip) {
            withContext(Dispatchers.IO) { s.exports.writeFullZip(this@respondOutputStream) }
        }
    }

    serve(Endpoints.backupList) { io { s.backups.list() } }
    serve(Endpoints.createBackup) { io { s.backups.create("manual") } }
    serve(Endpoints.downloadBackup) {
        val file = s.backups.resolve(path("name"))
        call.attachment(file.fileName.toString())
        call.respondFile(file.toFile())
    }
    serve(Endpoints.deleteBackup) { io { s.backups.delete(path("name")) } }
    serve(Endpoints.restoreBackup) {
        val source = s.backups.resolve(path("name"))
        io {
            val staged = Files.createTempFile(createdTmp(s), "restore-", ".db")
            try {
                Files.copy(source, staged, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                s.backups.restore(staged)
            } finally {
                Files.deleteIfExists(staged)
            }
        }
    }
    serve(Endpoints.restoreUpload) { withUpload(s, call) { file -> io { s.backups.restore(file) } } }

    route("/api/{...}") {
        handle { throw ApiException(HttpStatusCode.NotFound.value, "not_found") }
    }
}

private fun <I, D> Route.crud(
    endpoints: Crud<I, D>,
    spec: TableSpec,
    entries: EntryService,
    create: (I) -> D,
    update: (String, I) -> D,
) {
    serve(endpoints.create) { io { create(input) } }
    serve(endpoints.update) { io { update(path("id"), input) } }
    serve(endpoints.delete) { io { entries.delete(spec, path("id"), query("baseRev")?.toLongOrNull()) } }
}

private fun info(s: Services) = InfoDto(
    name = "MCAS Tracker Server",
    version = s.config.version,
    schemaVersion = s.db.schemaVersion,
    timeZone = s.config.zone.id,
    needsSetup = s.auth.needsSetup(),
    serverTime = System.currentTimeMillis(),
    maxFileBytes = s.config.maxFileBytes,
    apiVersion = API_VERSION,
    apiRevision = API_REVISION,
)

/** The address the app should use: MCAS_BASE_URL if set, otherwise the one this request came in on. */
private fun ApplicationCall.serverUrl(s: Services): String = s.config.baseUrl ?: run {
    val origin = request.origin
    val defaultPort = (origin.scheme == "https" && origin.serverPort == 443) || (origin.scheme == "http" && origin.serverPort == 80)
    "${origin.scheme}://${origin.serverHost}${if (defaultPort) "" else ":${origin.serverPort}"}"
}

private fun ApplicationCall.setSessionCookie(s: Services, token: String, expiresAt: Long) {
    val secure = s.config.secureCookies ?: (request.origin.scheme == "https")
    response.cookies.append(
        Cookie(
            name = AuthService.COOKIE,
            value = token,
            encoding = CookieEncoding.RAW,
            maxAge = ((expiresAt - System.currentTimeMillis()) / 1000).toInt(),
            path = "/",
            secure = secure,
            httpOnly = true,
            extensions = mapOf("SameSite" to "Strict"),
        ),
    )
}

private fun ApplicationCall.attachment(fileName: String) {
    response.header(
        HttpHeaders.ContentDisposition,
        ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, fileName).toString(),
    )
}

/**
 * Inline for viewing, attachment for downloads. `filename` is ASCII only; names with other characters
 * also get a UTF-8 `filename*` (Ktor writes it without the `utf-8''` prefix for plain ASCII names).
 */
private fun disposition(inline: Boolean, fileName: String): String {
    val ascii = AttachmentService.asciiFileName(fileName)
    val base = (if (inline) ContentDisposition.Inline else ContentDisposition.Attachment)
        .withParameter(ContentDisposition.Parameters.FileName, ascii)
    return (if (ascii == fileName) base else base.withParameter(ContentDisposition.Parameters.FileNameAsterisk, fileName)).toString()
}

/** Stored files never change, so the content hash is the ETag; private, revalidated on every use. */
private suspend fun ApplicationCall.sendFile(path: Path, type: ContentType, etag: String) {
    response.header("Cross-Origin-Resource-Policy", "same-origin")
    response.header(HttpHeaders.CacheControl, "private, no-cache")
    response.header(HttpHeaders.ETag, etag)
    if (request.headers[HttpHeaders.IfNoneMatch] == etag) {
        respond(HttpStatusCode.NotModified)
        return
    }
    respond(LocalPathContent(path, type))
}

private fun createdTmp(s: Services): Path = Files.createDirectories(s.config.tmpDir)

/** Streams the request body into a temp file (size-limited) and cleans up afterwards. */
private suspend fun <T> withUpload(s: Services, call: ApplicationCall, block: suspend (Path) -> T): T {
    val dir = Files.createTempDirectory(createdTmp(s), "upload-")
    val file = dir.resolve("upload.bin")
    try {
        withContext(Dispatchers.IO) {
            call.receiveChannel().toInputStream().use { input ->
                Files.newOutputStream(file).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > s.config.maxUploadBytes) {
                            throw ApiException(HttpStatusCode.PayloadTooLarge.value, "too_large")
                        }
                        output.write(buffer, 0, read)
                    }
                    if (total == 0L) badRequest("validation", "empty upload")
                }
            }
        }
        return block(file)
    } finally {
        withContext(Dispatchers.IO) { dir.toFile().deleteRecursively() }
    }
}

private suspend fun sendGenerated(s: Services, call: ApplicationCall, fileName: String, write: (java.io.OutputStream) -> Unit) {
    val file = withContext(Dispatchers.IO) {
        val target = Files.createTempFile(createdTmp(s), "download-", ".zip")
        Files.newOutputStream(target).use(write)
        target
    }
    try {
        call.attachment(fileName)
        call.respondFile(file.toFile())
    } finally {
        withContext(Dispatchers.IO) { Files.deleteIfExists(file) }
    }
}
