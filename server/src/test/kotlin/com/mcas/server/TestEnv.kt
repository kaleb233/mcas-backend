package com.mcas.server

import com.mcas.server.config.AppConfig
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong
import com.mcas.server.api.ApiException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Controllable clock: starts at a fixed instant and only moves when told to. */
class TestClock(start: Long = 1_796_000_000_000L) {
    private val now = AtomicLong(start)
    fun now(): Long = now.get()
    fun advance(ms: Long = 1_000) = now.addAndGet(ms)
}

object Fixtures {
    private val repoRoot: Path = Path.of(System.getProperty("mcas.repoRoot") ?: "..").toAbsolutePath().normalize()
    val appBackup: Path get() = repoRoot.resolve("fixtures/app-backup-v1.db")
    val appExport: Path get() = repoRoot.resolve("fixtures/app-export-v1.zip")
    val webTypes: Path get() = repoRoot.resolve("web/src/api/types.gen.ts")

    /** Writable copy of the fixture backup, so a test can simulate changes made on the phone. */
    fun appBackupCopy(dir: Path): Path {
        val copy = dir.resolve("phone-${System.nanoTime()}.db")
        Files.copy(appBackup, copy)
        return copy
    }
}

fun testConfig(dataDir: Path) = AppConfig(
    host = "127.0.0.1",
    port = 0,
    dataDir = dataDir,
    webDir = null,
    zone = ZoneId.of("Europe/Berlin"),
    version = "test",
    baseUrl = null,
    trustProxy = false,
    secureCookies = false,
    backupTime = LocalTime.of(3, 30),
    autoBackups = false,
    maxUploadBytes = 64L * 1024 * 1024,
)

fun <T> withServices(
    clock: TestClock = TestClock(),
    configure: (AppConfig) -> AppConfig = { it },
    block: (Services, Path) -> T,
): T {
    val dir = Files.createTempDirectory("mcas-test-")
    val services = Services(configure(testConfig(dir)), clock::now).start()
    try {
        return block(services, dir)
    } finally {
        services.close()
        dir.toFile().deleteRecursively()
    }
}

/** Runs [block] against a real HTTP pipeline with a logged-in, cookie-keeping JSON client. */
fun apiTest(
    clock: TestClock = TestClock(),
    configure: (AppConfig) -> AppConfig = { it },
    block: suspend ApplicationTestBuilder.(HttpClient, Services) -> Unit,
) =
    withServices(clock, configure) { services, _ ->
        testApplication {
            application { mcasModule(services) }
            val client = createClient {
                install(ContentNegotiation) { json(AppJson) }
                install(HttpCookies)
                defaultRequest { header("X-Requested-With", "mcas") }
            }
            val setup = client.post("/api/setup") {
                contentType(ContentType.Application.Json)
                setBody(mapOf("username" to "tester", "password" to "correct-horse"))
            }
            assertEquals(HttpStatusCode.Created, setup.status)
            block(client, services)
        }
    }

/** Asserts that [block] fails with an [ApiException] of [status] and [code]. */
fun assertApiError(status: Int, code: String, block: () -> Unit) {
    val error = assertFailsWith<ApiException> { block() }
    assertEquals(status to code, error.status.value to error.code, error.message)
}
