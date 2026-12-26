package com.mcas.server

import com.mcas.core.service.Operations
import com.mcas.server.analysis.AnalysisService
import com.mcas.core.api.ApiException
import com.mcas.server.api.ChallengeService
import com.mcas.core.service.DayService
import com.mcas.core.service.EntryService
import com.mcas.core.service.EveningService
import com.mcas.core.service.TrialService
import com.mcas.server.api.AttachmentService
import com.mcas.core.api.ErrorDto
import com.mcas.server.api.LabService
import com.mcas.core.service.ScheduleService
import com.mcas.server.api.ScheduleSuggestions
import com.mcas.core.service.ProfileService
import com.mcas.server.api.ReportService
import com.mcas.server.api.StandTestService
import com.mcas.core.service.FindingsService
import com.mcas.core.service.VitalService
import com.mcas.server.auth.AuthService
import com.mcas.server.auth.DeviceService
import com.mcas.server.backup.BackupScheduler
import com.mcas.server.backup.BackupService
import com.mcas.server.config.AppConfig
import com.mcas.server.db.ChangeBus
import com.mcas.server.db.Database
import com.mcas.core.store.RowStore
import com.mcas.core.store.Seeds
import com.mcas.server.db.SettingsStore
import com.mcas.core.store.ValueException
import com.mcas.core.sync.SyncService
import com.mcas.server.files.FileStore
import com.mcas.server.files.Thumbnails
import com.mcas.server.importexport.ExportService
import com.mcas.server.importexport.ImportService
import com.mcas.server.web.CsrfProtection
import com.mcas.server.web.SecurityHeaders
import com.mcas.server.web.apiRoutes
import com.mcas.server.web.publicRoutes
import com.mcas.server.web.webRoutes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.excludeContentType
import io.ktor.server.plugins.compression.matchContentType
import io.ktor.server.plugins.compression.minimumSize
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.util.cio.ChannelWriteException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import java.nio.channels.ClosedChannelException
import java.nio.file.Files
import com.mcas.core.api.McasJson

/** The API's JSON, shared with the clients (core). */
val AppJson: Json = McasJson

/** Wires all services; one instance per running server (tests create their own). */
class Services(val config: AppConfig, val clock: () -> Long = System::currentTimeMillis) {
    init {
        // Thumbnails use AWT image classes; the server never has a display.
        System.setProperty("java.awt.headless", "true")
    }

    val changes = ChangeBus()
    val db = Database(config.dbFile, changes = changes)
    val store = RowStore(clock, changes)
    val auth = AuthService(db, clock)
    val devices = DeviceService(db, clock)
    val backups = BackupService(
        db, config.backupDir, config.zone, clock,
        afterRestore = { conn -> Seeds.ensure(conn, store) },
        preserve = { conn -> devices.capture(conn).let { rows -> { restored -> devices.reinstate(restored, rows) } } },
        restored = { changes.reset() },
    )
    val files = FileStore(config.filesDir, config.cacheDir)
    val thumbnails = Thumbnails(files)
    val exports = ExportService(db, store, config.tmpDir, config.version, files)
    val days = DayService(db, store, config.zone, files::exists)
    val entries = EntryService(db, store)
    val findings = FindingsService(db, config.zone, clock)
    val analysis = AnalysisService(db, config.zone, clock, findings)
    val schedules = ScheduleService(db, store, entries, config.zone)
    val evenings = EveningService(db, store, entries, config.zone)
    val trials = TrialService(db, store, entries, schedules, config.zone)
    val imports = ImportService(db, store, backups, then = { TrialService.holdBack(it, store, config.zone) })
    val scheduleSuggestions = ScheduleSuggestions(db, store, config.zone)
    val challenges = ChallengeService(db, store, entries, analysis, config.zone)
    val labs = LabService(db, store, entries, config.zone)
    val vitals = VitalService(db, store, entries, config.zone)
    val standTests = StandTestService(db, store, entries, config.zone)
    val attachments = AttachmentService(db, store, entries, files, thumbnails, backups, config.zone, config.maxFileBytes)
    val profile = ProfileService(db, store, config.zone)
    val reports = ReportService(db, store, config.zone, findings, labs, standTests, attachments, profile, trials)
    /** The endpoints the phone answers with the same code (core); [com.mcas.server.web.apiRoutes] serves them. */
    val operations = Operations(entries, days, profile, vitals, schedules, evenings, trials, findings, clock, config.zone)
    val sync = SyncService(db, store, entries, operations, config.zone) { conn -> SettingsStore.get(conn, SettingsStore.SERVER_EPOCH).orEmpty() }

    fun start(): Services {
        // Not with the nightly ones: the scheduler starts after the schema has changed. Without this backup nothing changes.
        if (db.needsUpdate()) backups.beforeUpdate()
        db.start()
        files.start()
        db.write {
            SettingsStore.ensureEpoch(it)
            Seeds.ensure(it, store)
        }
        config.tmpDir.toFile().deleteRecursively()
        Files.createDirectories(config.tmpDir)
        return this
    }

    fun close() = db.close()
}

fun main() {
    val log = LoggerFactory.getLogger("com.mcas.server")
    val config = AppConfig.fromEnv()
    log.info("MCAS Tracker Server {} starting (data: {}, web: {}, zone: {})", config.version, config.dataDir, config.webDir, config.zone)
    val services = Services(config).start()
    val server = embeddedServer(Netty, port = config.port, host = config.host) {
        mcasModule(services, startScheduler = true)
    }
    Runtime.getRuntime().addShutdownHook(
        Thread {
            server.stop(1_000, 5_000)
            services.close()
        },
    )
    server.start(wait = true)
}

fun Application.mcasModule(services: Services, startScheduler: Boolean = false) {
    val log = LoggerFactory.getLogger("com.mcas.server.http")
    val config = services.config

    install(ContentNegotiation) { json(AppJson) }
    install(Compression) {
        gzip {
            minimumSize(1024)
            matchContentType(ContentType.Application.Json, ContentType.Text.Any, ContentType.Application.JavaScript)
            // An event stream must reach the client event by event, not when a compression buffer is full.
            excludeContentType(ContentType.Text.EventStream)
        }
    }
    install(CallLogging) {
        level = Level.INFO
        filter { it.request.path().startsWith("/api/") }
    }
    if (config.trustProxy) install(XForwardedHeaders)
    install(StatusPages) {
        exception<ApiException> { call, e ->
            call.respond(HttpStatusCode.fromValue(e.status), ErrorDto(e.code, e.message, e.details))
        }
        exception<ValueException> { call, e ->
            call.respond(HttpStatusCode.BadRequest, ErrorDto("validation", e.message))
        }
        exception<BadRequestException> { call, e ->
            val cause = generateSequence<Throwable>(e) { it.cause }.firstOrNull { it is SerializationException }
            call.respond(HttpStatusCode.BadRequest, ErrorDto("bad_request", cause?.message ?: e.message))
        }
        exception<Throwable> { call, e ->
            if (isClientGone(e)) return@exception log.debug("The client of {} is gone", call.request.path())
            log.error("Unhandled error on {}", call.request.path(), e)
            call.respond(HttpStatusCode.InternalServerError, ErrorDto("internal", "internal server error"))
        }
    }
    install(SecurityHeaders)
    install(CsrfProtection)

    routing {
        publicRoutes(services)
        apiRoutes(services)
        webRoutes(config.webDir)
    }

    if (startScheduler && config.autoBackups) {
        BackupScheduler(services.backups, config.backupTime, config.zone).start(this)
    }
}

/**
 * Whether writing failed because the client has closed the connection, as every event stream ends when a tab is closed or a phone loses
 * its network. Nothing went wrong then, and nobody is left to answer.
 */
private fun isClientGone(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(10).any { it is ChannelWriteException || it is ClosedChannelException }
