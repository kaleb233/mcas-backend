package com.mcas.server.web

import com.mcas.server.Services
import com.mcas.server.analysis.DayOutcome
import com.mcas.server.api.ApiException
import com.mcas.server.api.ApplyVerdictInput
import com.mcas.server.api.AttachmentInput
import com.mcas.server.api.AttachmentService
import com.mcas.server.api.UploadParams
import com.mcas.server.files.FileTypes
import io.ktor.http.ContentType
import io.ktor.server.http.content.LocalPathContent
import io.ktor.server.response.respondOutputStream
import com.mcas.server.api.ContainerInput
import com.mcas.server.api.CredentialsInput
import com.mcas.server.api.DayTagInput
import com.mcas.server.api.DrinkInput
import com.mcas.server.api.EntryService
import com.mcas.server.api.FoodInput
import com.mcas.server.api.InfoDto
import com.mcas.server.api.LabResultBatchInput
import com.mcas.server.api.MealInput
import com.mcas.server.api.MedicationDefInput
import com.mcas.server.api.MedicationEntryInput
import com.mcas.server.api.NightEntryInput
import com.mcas.server.api.PasswordChangeInput
import com.mcas.server.api.ProfileInput
import com.mcas.server.api.ScheduleChangeInput
import com.mcas.server.api.TagInput
import com.mcas.server.api.SymptomDefInput
import com.mcas.server.api.SymptomEntryInput
import com.mcas.server.api.EpisodeInput
import com.mcas.server.api.UserDto
import com.mcas.server.api.Validation
import com.mcas.server.api.badRequest
import com.mcas.server.auth.AuthService
import com.mcas.server.db.TableSpec
import com.mcas.server.db.Tables
import com.mcas.server.importexport.ImportMode
import io.ktor.http.ContentDisposition
import io.ktor.http.Cookie
import io.ktor.http.CookieEncoding
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.userAgent
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

fun Route.publicRoutes(s: Services) {
    get("/healthz") {
        withContext(Dispatchers.IO) { s.db.read { it.createStatement().use { st -> st.execute("SELECT 1") } } }
        call.respondText("ok")
    }

    get("/api/info") {
        val needsSetup = withContext(Dispatchers.IO) { s.auth.needsSetup() }
        call.respond(
            InfoDto(
                name = "MCAS Tracker Server",
                version = s.config.version,
                schemaVersion = s.db.schemaVersion,
                timeZone = s.config.zone.id,
                needsSetup = needsSetup,
                serverTime = System.currentTimeMillis(),
                maxFileBytes = s.config.maxFileBytes,
            ),
        )
    }

    post("/api/setup") {
        val input = call.receive<CredentialsInput>()
        val session = withContext(Dispatchers.IO) { s.auth.setup(input.username, input.password, call.request.userAgent()) }
        call.setSessionCookie(s, session.token, session.expiresAt)
        call.respond(HttpStatusCode.Created, session.user)
    }

    post("/api/auth/login") {
        val input = call.receive<CredentialsInput>()
        val clientKey = call.request.origin.remoteHost
        val session = withContext(Dispatchers.IO) {
            s.auth.login(input.username, input.password, clientKey, call.request.userAgent())
        }
        call.setSessionCookie(s, session.token, session.expiresAt)
        call.respond(session.user)
    }

    post("/api/auth/logout") {
        val token = call.request.cookies[AuthService.COOKIE]
        withContext(Dispatchers.IO) { s.auth.logout(token) }
        call.response.cookies.append(
            Cookie(AuthService.COOKIE, "", maxAge = 0, path = "/", httpOnly = true, encoding = CookieEncoding.RAW),
        )
        call.respond(HttpStatusCode.NoContent)
    }
}

fun Route.apiRoutes(s: Services) = authenticated(s.auth) {
    route("/api") {
        get("/auth/me") { call.respond<UserDto>(call.sessionUser.user) }

        post("/auth/password") {
            val input = call.receive<PasswordChangeInput>()
            val session = call.sessionUser
            withContext(Dispatchers.IO) {
                s.auth.changePassword(session.user.id, input.currentPassword, input.newPassword, session.token)
            }
            call.respond(HttpStatusCode.NoContent)
        }

        get("/days") {
            val today = LocalDate.now(s.config.zone)
            val to = call.request.queryParameters["to"]?.let { Validation.date(it, "to") } ?: today.toString()
            val from = call.request.queryParameters["from"]?.let { Validation.date(it, "from") }
                ?: LocalDate.parse(to).minusDays(30).toString()
            call.respond(withContext(Dispatchers.IO) { s.days.summaries(from, to) })
        }

        get("/days/{date}") {
            val date = Validation.date(call.parameters["date"])
            call.respond(withContext(Dispatchers.IO) { s.days.detail(date) })
        }

        patch("/daily-logs/{date}") {
            val patch = call.receive<JsonObject>()
            call.respond(withContext(Dispatchers.IO) { s.entries.patchDailyLog(call.parameters["date"]!!, patch) })
        }

        crud(s.entries, "/drinks", Tables.drinkEntries, s.entries::createDrink, s.entries::updateDrink)
        crud(s.entries, "/meals", Tables.mealEntries, s.entries::createMeal, s.entries::updateMeal)
        crud(s.entries, "/medication-entries", Tables.medicationEntries, s.entries::createMedicationEntry, s.entries::updateMedicationEntry)
        crud(s.entries, "/day-tags", Tables.dayTags, s.entries::createDayTag, s.entries::updateDayTag)
        crud(s.entries, "/night-entries", Tables.nightEntries, s.entries::createNightEntry, s.entries::updateNightEntry)
        crud(s.entries, "/symptom-entries", Tables.symptomEntries, s.entries::createSymptomEntry, s.entries::updateSymptomEntry)
        crud(s.entries, "/episodes", Tables.episodes, s.entries::createEpisode, s.entries::updateEpisode)

        get("/episodes") {
            val today = LocalDate.now(s.config.zone)
            val to = call.request.queryParameters["to"]?.let { Validation.date(it, "to") } ?: today.toString()
            val from = call.request.queryParameters["from"]?.let { Validation.date(it, "from") }
                ?: LocalDate.parse(to).minusDays(365).toString()
            call.respond(withContext(Dispatchers.IO) { s.days.episodes(from, to) })
        }

        get("/timeline") {
            val from = call.request.queryParameters["from"]?.toLongOrNull() ?: badRequest("validation", "from (epoch ms) is required")
            val to = call.request.queryParameters["to"]?.toLongOrNull() ?: badRequest("validation", "to (epoch ms) is required")
            call.respond(withContext(Dispatchers.IO) { s.days.timeline(from, to) })
        }

        route("/analysis") {
            fun ApplicationCall.analysisParams() = request.queryParameters.let { q ->
                s.analysis.params(q["from"], q["to"], q["window"], q["sources"], q["minSeverity"], q["days"])
            }
            get("/triggers") {
                val params = withContext(Dispatchers.IO) { call.analysisParams() }
                call.respond(withContext(Dispatchers.IO) { s.analysis.triggers(params) })
            }
            get("/triggers/{key}") {
                val params = withContext(Dispatchers.IO) { call.analysisParams() }
                call.respond(withContext(Dispatchers.IO) { s.analysis.trigger(call.parameters["key"]!!, params) })
            }
            get("/days") {
                val outcome = when (call.request.queryParameters["outcome"] ?: "reaction") {
                    "reaction" -> DayOutcome.REACTION
                    "energy" -> DayOutcome.ENERGY
                    else -> badRequest("validation", "outcome must be reaction or energy")
                }
                val params = withContext(Dispatchers.IO) { call.analysisParams() }
                call.respond(withContext(Dispatchers.IO) { s.analysis.days(params, outcome) })
            }
            get("/correlations") {
                val params = withContext(Dispatchers.IO) { call.analysisParams() }
                call.respond(withContext(Dispatchers.IO) { s.analysis.correlations(params) })
            }
            get("/foods") { call.respond(withContext(Dispatchers.IO) { s.analysis.foods() }) }
            get("/medications") { call.respond(withContext(Dispatchers.IO) { s.analysis.therapy() }) }
        }
        get("/overview") {
            call.respond(withContext(Dispatchers.IO) { s.analysis.overview().copy(activeChallenge = s.challenges.activeSummary()) })
        }

        get("/challenges") { call.respond(withContext(Dispatchers.IO) { s.challenges.list() }) }
        get("/challenges/precheck") {
            val q = call.request.queryParameters
            val foodId = q["foodId"] ?: badRequest("validation", "foodId is required")
            call.respond(withContext(Dispatchers.IO) { s.challenges.precheck(foodId, q["startDate"] ?: badRequest("validation", "startDate is required")) })
        }
        crud(s.entries, "/challenges", Tables.foodChallenges, s.challenges::create, s.challenges::update)
        get("/challenges/{id}/evaluation") {
            call.respond(withContext(Dispatchers.IO) { s.challenges.evaluation(call.parameters["id"]!!) })
        }
        post("/challenges/{id}/apply-verdict") {
            val input = call.receive<ApplyVerdictInput>()
            call.respond(withContext(Dispatchers.IO) { s.challenges.applyVerdict(call.parameters["id"]!!, input) })
        }

        get("/catalog") { call.respond(withContext(Dispatchers.IO) { s.entries.catalog() }) }
        crud(s.entries, "/containers", Tables.containers, s.entries::createContainer, s.entries::updateContainer)
        crud(s.entries, "/foods", Tables.foodItems, s.entries::createFood, s.entries::updateFood)
        crud(s.entries, "/tags", Tables.tags, s.entries::createTag, s.entries::updateTag)
        crud(s.entries, "/medications", Tables.medicationDefs, s.entries::createMedicationDef, s.entries::updateMedicationDef)
        crud(s.entries, "/symptoms", Tables.symptomDefs, s.entries::createSymptomDef, s.entries::updateSymptomDef)

        get("/medication-schedules") { call.respond(withContext(Dispatchers.IO) { s.schedules.list() }) }
        get("/medication-schedules/suggestions") { call.respond(withContext(Dispatchers.IO) { s.schedules.suggestions() }) }
        crud(s.entries, "/medication-schedules", Tables.medicationSchedules, s.schedules::create, s.schedules::update)
        post("/medication-schedules/{id}/change") {
            val input = call.receive<ScheduleChangeInput>()
            call.respond(HttpStatusCode.Created, withContext(Dispatchers.IO) { s.schedules.change(call.parameters["id"]!!, input) })
        }

        crud(s.entries, "/lab-tests", Tables.labTests, s.labs::createTest, s.labs::updateTest)
        get("/lab-results") {
            val q = call.request.queryParameters
            call.respond(withContext(Dispatchers.IO) { s.labs.results(q["testId"], q["episodeId"], q["from"], q["to"]) })
        }
        post("/lab-results/batch") {
            val input = call.receive<LabResultBatchInput>()
            call.respond(HttpStatusCode.Created, withContext(Dispatchers.IO) { s.labs.createBatch(input) })
        }
        crud(s.entries, "/lab-results", Tables.labResults, s.labs::createResult, s.labs::updateResult)
        get("/labs/report") { call.respond(withContext(Dispatchers.IO) { s.labs.report() }) }

        crud(s.entries, "/vitals", Tables.vitalEntries, s.vitals::create, s.vitals::update)
        get("/vitals/report") {
            val q = call.request.queryParameters
            call.respond(withContext(Dispatchers.IO) { s.vitals.report(q["from"], q["to"]) })
        }
        get("/stand-tests") {
            val q = call.request.queryParameters
            call.respond(withContext(Dispatchers.IO) { s.standTests.list(q["from"], q["to"]) })
        }
        get("/stand-tests/precheck") { call.respond(withContext(Dispatchers.IO) { s.standTests.precheck() }) }
        crud(s.entries, "/stand-tests", Tables.standTests, s.standTests::create, s.standTests::update)
        get("/stand-tests/{id}/evaluation") {
            call.respond(withContext(Dispatchers.IO) { s.standTests.evaluation(call.parameters["id"]!!) })
        }

        get("/attachments") {
            val q = call.request.queryParameters
            call.respond(withContext(Dispatchers.IO) { s.attachments.list(q["episodeId"], q["challengeId"], q["date"], q["from"], q["to"], q["kind"]) })
        }
        post("/attachments") {
            val q = call.request.queryParameters
            val params = UploadParams(
                fileName = q["fileName"],
                kind = q["kind"],
                docType = q["docType"],
                date = q["date"],
                timestamp = q["timestamp"]?.let { it.toLongOrNull() ?: badRequest("validation", "timestamp must be epoch ms") },
                episodeId = q["episodeId"],
                challengeId = q["challengeId"],
            )
            val created = withContext(Dispatchers.IO) { call.receiveChannel().toInputStream().use { s.attachments.upload(it, params) } }
            call.respond(HttpStatusCode.Created, created)
        }
        put("/attachments/{id}") {
            val input = call.receive<AttachmentInput>()
            call.respond(withContext(Dispatchers.IO) { s.attachments.update(call.parameters["id"]!!, input) })
        }
        delete("/attachments/{id}") {
            val baseRev = call.request.queryParameters["baseRev"]?.toLongOrNull()
            withContext(Dispatchers.IO) { s.attachments.delete(call.parameters["id"]!!, baseRev) }
            call.respond(HttpStatusCode.NoContent)
        }
        get("/attachments/{id}/content") {
            val (attachment, path) = withContext(Dispatchers.IO) { s.attachments.content(call.parameters["id"]!!) }
            val inline = call.request.queryParameters["download"] != "true" && FileTypes.forMime(attachment.mime)?.inline == true
            // Browser PDF viewers break with a sandbox CSP and ignore the others; images and downloads get the strict one.
            call.attributes.put(CspOverride, if (inline && attachment.mime == FileTypes.PDF) "" else FILE_CSP)
            call.response.header(HttpHeaders.ContentDisposition, disposition(inline, attachment.fileName))
            call.sendFile(path, ContentType.parse(attachment.mime), "\"${attachment.sha256}\"")
        }
        get("/attachments/{id}/thumbnail") {
            val (attachment, path) = withContext(Dispatchers.IO) { s.attachments.thumbnail(call.parameters["id"]!!) }
            call.attributes.put(CspOverride, FILE_CSP)
            call.sendFile(path, ContentType.Image.JPEG, "\"thumb-${attachment.sha256}\"")
        }
        get("/files/stats") { call.respond(withContext(Dispatchers.IO) { s.attachments.stats() }) }
        post("/files/cleanup") { call.respond(withContext(Dispatchers.IO) { s.attachments.cleanup() }) }

        get("/profile") { call.respond(withContext(Dispatchers.IO) { s.profile.get() }) }
        put("/profile") {
            val input = call.receive<ProfileInput>()
            call.respond(withContext(Dispatchers.IO) { s.profile.put(input) })
        }
        get("/reports/doctor") {
            val q = call.request.queryParameters
            call.respond(withContext(Dispatchers.IO) { s.reports.doctor(q["from"], q["to"]) })
        }

        get("/history/{table}/{id}") {
            call.respond(withContext(Dispatchers.IO) { s.entries.history(call.parameters["table"]!!, call.parameters["id"]!!) })
        }

        post("/import") {
            val mode = when (call.request.queryParameters["mode"] ?: "merge") {
                "merge" -> ImportMode.MERGE
                "replace" -> ImportMode.REPLACE
                "add" -> ImportMode.ADD
                else -> badRequest("validation", "mode must be merge, replace or add")
            }
            val force = call.request.queryParameters["force"] == "true"
            withUpload(s, call) { file ->
                call.respond(withContext(Dispatchers.IO) { s.imports.import(file, mode, force) })
            }
        }

        get("/export/app-csv") {
            sendGenerated(s, call, "mcas-tracker-${LocalDate.now(s.config.zone)}.zip") { s.exports.writeAppCsvZip(it) }
        }

        get("/export/full") {
            // Streamed: with photos and documents the archive can be large, so no temporary copy.
            call.attachment("mcas-server-export-${LocalDate.now(s.config.zone)}.zip")
            call.respondOutputStream(ContentType.Application.Zip) {
                withContext(Dispatchers.IO) { s.exports.writeFullZip(this@respondOutputStream) }
            }
        }

        get("/backups") { call.respond(withContext(Dispatchers.IO) { s.backups.list() }) }

        post("/backups") {
            call.respond(HttpStatusCode.Created, withContext(Dispatchers.IO) { s.backups.create("manual") })
        }

        get("/backups/{name}") {
            val file = s.backups.resolve(call.parameters["name"]!!)
            call.attachment(file.fileName.toString())
            call.respondFile(file.toFile())
        }

        delete("/backups/{name}") {
            withContext(Dispatchers.IO) { s.backups.delete(call.parameters["name"]!!) }
            call.respond(HttpStatusCode.NoContent)
        }

        post("/backups/{name}/restore") {
            val source = s.backups.resolve(call.parameters["name"]!!)
            val safety = withContext(Dispatchers.IO) {
                val staged = Files.createTempFile(createdTmp(s), "restore-", ".db")
                try {
                    Files.copy(source, staged, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    s.backups.restore(staged)
                } finally {
                    Files.deleteIfExists(staged)
                }
            }
            call.respond(safety)
        }

        post("/backups/restore-upload") {
            withUpload(s, call) { file ->
                call.respond(withContext(Dispatchers.IO) { s.backups.restore(file) })
            }
        }

        route("{...}") {
            handle { throw ApiException(HttpStatusCode.NotFound, "not_found") }
        }
    }
}

private inline fun <reified I : Any, reified D : Any> Route.crud(
    entries: EntryService,
    path: String,
    spec: TableSpec,
    crossinline create: (I) -> D,
    crossinline update: (String, I) -> D,
) {
    post(path) {
        val input = call.receive<I>()
        call.respond(HttpStatusCode.Created, withContext(Dispatchers.IO) { create(input) })
    }
    put("$path/{id}") {
        val input = call.receive<I>()
        call.respond(withContext(Dispatchers.IO) { update(call.parameters["id"]!!, input) })
    }
    delete("$path/{id}") {
        val baseRev = call.request.queryParameters["baseRev"]?.toLongOrNull()
        withContext(Dispatchers.IO) { entries.delete(spec, call.parameters["id"]!!, baseRev) }
        call.respond(HttpStatusCode.NoContent)
    }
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
private suspend fun withUpload(s: Services, call: ApplicationCall, block: suspend (Path) -> Unit) {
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
                            throw ApiException(HttpStatusCode.PayloadTooLarge, "too_large")
                        }
                        output.write(buffer, 0, read)
                    }
                    if (total == 0L) badRequest("validation", "empty upload")
                }
            }
        }
        block(file)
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
