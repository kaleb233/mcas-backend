package com.mcas.server

import com.mcas.core.api.ChangeEventDto
import com.mcas.core.api.InfoDto
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import com.mcas.core.api.API_VERSION
import com.mcas.core.api.ReadyEventDto
import io.ktor.client.call.body
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Live updates over server-sent events (ADR 0018). */
class EventsTest {
    private suspend fun ByteReadChannel.nextEvent(skipPings: Boolean = true): Pair<String, String> {
        var name = ""
        var data = ""
        while (true) {
            val line = readUTF8Line() ?: error("event stream closed")
            when {
                line.startsWith("event: ") -> name = line.removePrefix("event: ")
                line.startsWith("data: ") -> data = line.removePrefix("data: ")
                line.isEmpty() && name.isNotEmpty() -> {
                    if (!(skipPings && name == "ping")) return name to data
                    name = ""
                }
            }
        }
    }

    @Test
    fun `commits arrive as change events, rollbacks do not, a restore resets`() = apiTest { client, services ->
        services.changes.pingIntervalMs = 150
        val backup = services.backups.create("manual")
        client.prepareGet("/api/events").execute { response ->
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("text/event-stream", response.headers[HttpHeaders.ContentType]?.substringBefore(';'))
            assertEquals("no-cache", response.headers[HttpHeaders.CacheControl])
            val events = response.bodyAsChannel()
            val (readyName, readyData) = events.nextEvent()
            assertEquals("ready", readyName)
            val start = AppJson.decodeFromString(ReadyEventDto.serializer(), readyData).rev

            val drink = buildJsonObject { put("date", "2026-11-20"); put("timestamp", 1_795_165_200_000L); put("volumeMl", 250) }
            assertEquals(HttpStatusCode.Created, client.post("/api/drinks") { contentType(ContentType.Application.Json); setBody(drink) }.status)
            val (changeName, changeData) = events.nextEvent()
            assertEquals("change", changeName)
            val change = AppJson.decodeFromString(ChangeEventDto.serializer(), changeData)
            assertEquals(listOf("drink_entries"), change.tables)
            assertEquals(listOf("web"), change.sources)
            assertTrue(change.rev > start)

            // A rejected write commits nothing, so the next event is the idle ping.
            val invalid = buildJsonObject { put("date", "2026-11-20"); put("timestamp", 1_795_165_200_000L); put("volumeMl", 0) }
            assertEquals(HttpStatusCode.BadRequest, client.post("/api/drinks") { contentType(ContentType.Application.Json); setBody(invalid) }.status)
            assertEquals("ping", events.nextEvent(skipPings = false).first)

            val staged = Files.createTempFile("restore-", ".db")
            Files.copy(services.config.backupDir.resolve(backup.name), staged, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            services.backups.restore(staged)
            Files.deleteIfExists(staged)
            assertEquals("reset", events.nextEvent().first)
        }
    }

    /** Reads until the server closes the stream; the event names that still arrived. */
    private suspend fun ByteReadChannel.rest(): List<String> {
        val names = mutableListOf<String>()
        while (true) {
            val line = readUTF8Line() ?: return names
            if (line.startsWith("event: ")) names += line.removePrefix("event: ")
        }
    }

    @Test
    fun `a stream ends as soon as its device is disconnected`() = apiTest { client, services ->
        services.changes.pingIntervalMs = 150
        val code = client.post("/api/devices/pairing").body<PairingCodeDto>().code
        val paired = client.post("/api/devices/pair") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("code", code); put("deviceName", "Testhandy") })
        }.body<PairResultDto>()
        val device = createClient { defaultRequest { header(HttpHeaders.Authorization, "Bearer ${paired.token}") } }
        device.prepareGet("/api/events").execute { response ->
            val events = response.bodyAsChannel()
            assertEquals("ready", events.nextEvent().first)
            assertEquals(HttpStatusCode.NoContent, client.delete("/api/devices/${paired.deviceId}").status)
            val drink = buildJsonObject { put("date", "2026-11-20"); put("timestamp", 1_795_165_200_000L); put("volumeMl", 250) }
            assertEquals(HttpStatusCode.Created, client.post("/api/drinks") { contentType(ContentType.Application.Json); setBody(drink) }.status)
            assertEquals(emptyList(), events.rest())
        }
    }

    @Test
    fun `a stream ends with the session`() = apiTest { client, services ->
        services.changes.pingIntervalMs = 150
        client.prepareGet("/api/events").execute { response ->
            val events = response.bodyAsChannel()
            assertEquals("ready", events.nextEvent().first)
            assertEquals(HttpStatusCode.NoContent, client.post("/api/auth/logout").status)
            assertEquals(emptyList(), events.rest())
        }
    }

    @Test
    fun `info names the api level for clients`() = apiTest { client, _ ->
        assertEquals(API_VERSION, client.get("/api/info").body<InfoDto>().apiVersion)
    }
}
