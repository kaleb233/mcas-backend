package com.mcas.server

import com.mcas.core.store.string
import com.mcas.core.api.DeviceDto
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import com.mcas.core.api.UserDto
import com.mcas.server.auth.DeviceService
import com.mcas.core.store.query
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DevicesTest {
    private fun ApplicationTestBuilder.appClient(token: String? = null): HttpClient = createClient {
        install(ContentNegotiation) { json(AppJson) }
        defaultRequest {
            header("X-Requested-With", "mcas")
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        }
    }

    private suspend fun HttpClient.pair(code: String, name: String = "Pixel 9"): HttpResponse = post("/api/devices/pair") {
        contentType(ContentType.Application.Json)
        setBody(buildJsonObject { put("code", code); put("deviceName", name); put("platform", "android"); put("appVersion", "0.1.0") })
    }

    @Test
    fun `pairing code is a one-time QR link valid for ten minutes`() = apiTest { client, _ ->
        val code = client.post("/api/devices/pairing").body<PairingCodeDto>()
        assertTrue(Regex("^[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$").matches(code.code), code.code)
        assertEquals("http://localhost", code.url)
        assertEquals("mcas://pair?v=1&url=http%3A%2F%2Flocalhost&code=${code.code.replace("-", "")}", code.link)
        assertEquals(code.qr.size, code.qr.modules.size)
        assertTrue(code.qr.modules.all { it.length == code.qr.size && it.all { c -> c == '0' || c == '1' } })
        assertEquals(1_796_000_000_000L + DeviceService.CODE_TTL_MS, code.expiresAt)

        val app = appClient()
        // typed in lower case without the dash, with O for 0 and I/L for 1 – still the same code
        val typed = code.code.replace("-", "").lowercase().replace('0', 'o').replace('1', 'l')
        val paired = app.pair(typed)
        assertEquals(HttpStatusCode.Created, paired.status)
        val result = paired.body<PairResultDto>()
        assertTrue(result.token.startsWith("mcas_"))
        assertEquals("tester", result.user.username)
        assertEquals("test", result.info.version)

        val reused = app.pair(code.code)
        assertEquals(HttpStatusCode.BadRequest, reused.status)
        assertEquals("invalid_code", reused.body<ErrorDto>().error)
    }

    @Test
    fun `codes expire, a new code replaces the old one and the server stores only hashes`() {
        val clock = TestClock()
        apiTest(clock) { client, services ->
            val app = appClient()
            val first = client.post("/api/devices/pairing").body<PairingCodeDto>()
            val second = client.post("/api/devices/pairing").body<PairingCodeDto>()
            assertEquals("invalid_code", app.pair(first.code).body<ErrorDto>().error)

            clock.advance(DeviceService.CODE_TTL_MS + 1)
            assertEquals("invalid_code", app.pair(second.code).body<ErrorDto>().error)

            val third = client.post("/api/devices/pairing").body<PairingCodeDto>()
            val token = app.pair(third.code).body<PairResultDto>().token
            val stored = services.db.read { conn ->
                conn.query("SELECT tokenHash FROM devices") { it.string(1) } + conn.query("SELECT codeHash FROM pairing_codes") { it.string(1) }
            }
            assertTrue(stored.none { it.contains(token) || it.contains(third.code.replace("-", "")) })
            assertTrue(stored.all { it.matches(Regex("^[0-9a-f]{64}$")) })
        }
    }

    @Test
    fun `wrong codes are rate limited like logins`() = apiTest { _, _ ->
        val app = appClient()
        repeat(10) { assertEquals(HttpStatusCode.BadRequest, app.pair("ZZZZ-ZZZZ").status) }
        val limited = app.pair("ZZZZ-ZZZZ")
        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertEquals("rate_limited", limited.body<ErrorDto>().error)
    }

    @Test
    fun `device token works on journal endpoints but not on administrative ones`() = apiTest { client, _ ->
        val code = client.post("/api/devices/pairing").body<PairingCodeDto>()
        val token = appClient().pair(code.code).body<PairResultDto>().token
        val device = appClient(token)

        assertEquals("tester", device.get("/api/auth/me").body<UserDto>().username)
        assertEquals(HttpStatusCode.OK, device.get("/api/days").status)
        val drink = device.post("/api/drinks") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("date", "2026-11-20"); put("timestamp", 1_795_000_000_000L); put("volumeMl", 250) })
        }
        assertEquals(HttpStatusCode.Created, drink.status)

        // The full export holds a copy of the whole database, password hash included.
        for (forbidden in listOf("/api/backups", "/api/devices", "/api/export/full")) {
            val response = device.get(forbidden)
            assertEquals(HttpStatusCode.Forbidden, response.status, forbidden)
            assertEquals("device_forbidden", response.body<ErrorDto>().error)
        }
        assertEquals(HttpStatusCode.Forbidden, device.post("/api/import").status)
        assertEquals(HttpStatusCode.Forbidden, device.post("/api/devices/pairing").status)
        assertEquals(HttpStatusCode.Forbidden, device.post("/api/files/cleanup").status)

        // The CSRF rule applies to device writes too.
        val noHeader = createClient { defaultRequest { header(HttpHeaders.Authorization, "Bearer $token") } }
        assertEquals(HttpStatusCode.Forbidden, noHeader.post("/api/drinks").status)

        // A web session is not a device.
        assertEquals("device_only", client.get("/api/devices/me").body<ErrorDto>().error)
        assertEquals("Pixel 9", device.get("/api/devices/me").body<DeviceDto>().name)

        assertEquals(HttpStatusCode.Unauthorized, appClient("mcas_unknown").get("/api/days").status)
        assertEquals(HttpStatusCode.Unauthorized, appClient("not-a-token").get("/api/days").status)
    }

    @Test
    fun `a bearer header from a reverse proxy does not hide the session cookie`() = apiTest { client, _ ->
        val response = client.get("/api/days") { header(HttpHeaders.Authorization, "Bearer proxy-issued-token") }
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `disconnecting a device stops its token at once`() = apiTest { client, _ ->
        val code = client.post("/api/devices/pairing").body<PairingCodeDto>()
        val result = appClient().pair(code.code).body<PairResultDto>()
        val device = appClient(result.token)
        assertEquals(listOf(result.deviceId), client.get("/api/devices").body<List<DeviceDto>>().map { it.id })

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/devices/${result.deviceId}").status)
        val refused = device.get("/api/days")
        assertEquals(HttpStatusCode.Unauthorized, refused.status)
        assertEquals("device_revoked", refused.body<ErrorDto>().error)
        assertEquals(emptyList(), client.get("/api/devices").body<List<DeviceDto>>())
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/devices/${result.deviceId}").status)

        // A device can disconnect itself (switching the app to standalone).
        val second = appClient().pair(client.post("/api/devices/pairing").body<PairingCodeDto>().code).body<PairResultDto>()
        assertNotEquals(result.token, second.token)
        val secondDevice = appClient(second.token)
        assertEquals(HttpStatusCode.NoContent, secondDevice.delete("/api/devices/me").status)
        assertEquals("device_revoked", secondDevice.get("/api/days").body<ErrorDto>().error)
    }

    @Test
    fun `last seen is updated at most every five minutes`() {
        val clock = TestClock()
        apiTest(clock) { client, _ ->
            val result = appClient().pair(client.post("/api/devices/pairing").body<PairingCodeDto>().code).body<PairResultDto>()
            val device = appClient(result.token)
            suspend fun lastSeen() = client.get("/api/devices").body<List<DeviceDto>>().single().lastSeenAt
            val paired = lastSeen()
            clock.advance(60_000)
            device.get("/api/days")
            assertEquals(paired, lastSeen())
            clock.advance(5 * 60_000)
            device.get("/api/days")
            assertEquals(clock.now(), lastSeen())
        }
    }

    @Test
    fun `restoring a backup keeps the current device list`() = apiTest { client, services ->
        val kept = appClient().pair(client.post("/api/devices/pairing").body<PairingCodeDto>().code).body<PairResultDto>()
        val revokedLater = appClient().pair(client.post("/api/devices/pairing").body<PairingCodeDto>().code).body<PairResultDto>()
        val backup = services.backups.create("manual")
        client.delete("/api/devices/${revokedLater.deviceId}")
        val pairedLater = appClient().pair(client.post("/api/devices/pairing").body<PairingCodeDto>().code).body<PairResultDto>()

        val staged = Files.createTempFile("restore-", ".db")
        Files.copy(services.config.backupDir.resolve(backup.name), staged, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        services.backups.restore(staged)
        Files.deleteIfExists(staged)

        assertEquals(HttpStatusCode.OK, appClient(kept.token).get("/api/days").status)
        assertEquals(HttpStatusCode.OK, appClient(pairedLater.token).get("/api/days").status)
        assertEquals("device_revoked", appClient(revokedLater.token).get("/api/days").body<ErrorDto>().error)
        assertTrue(services.db.read { conn -> conn.query("SELECT 1 FROM pairing_codes") { true } }.isEmpty())
    }
}
