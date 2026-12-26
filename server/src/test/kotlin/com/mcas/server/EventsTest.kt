package com.mcas.server

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.mcas.core.api.ChangeEventDto
import com.mcas.core.api.InfoDto
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import com.mcas.core.api.API_VERSION
import com.mcas.core.api.ReadyEventDto
import com.mcas.server.auth.AuthService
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
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.net.Socket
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

    /** On a real connection: closing a tab ends its stream in the middle of a ping, dozens of times a day. */
    @Test
    fun `a client that goes away is no error`() = withServices { services, _ ->
        services.changes.pingIntervalMs = 20
        val session = services.auth.setup("tester", "correct-horse", null)
        val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as ch.qos.logback.classic.Logger
        val http = LoggerFactory.getLogger("com.mcas.server.http") as ch.qos.logback.classic.Logger
        val lines = ListAppender<ILoggingEvent>().apply { start() }
        root.addAppender(lines)
        http.level = Level.DEBUG
        val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") { mcasModule(services) }.start()
        try {
            Socket("127.0.0.1", runBlocking { server.engine.resolvedConnectors().first().port }).use { socket ->
                socket.soTimeout = 10_000
                socket.getOutputStream().write("GET /api/events HTTP/1.1\r\nHost: localhost\r\nCookie: ${AuthService.COOKIE}=${session.token}\r\n\r\n".toByteArray())
                val stream = socket.getInputStream().bufferedReader()
                while (stream.readLine() != "event: ping") Unit
                // Gone without a word, like a phone that has lost its network.
                socket.setSoLinger(true, 0)
            }
            val deadline = System.nanoTime() + 10_000_000_000
            fun ended() = synchronized(lines) { lines.list.toList() }.filter { "/api/events" in it.formattedMessage }
            while (ended().isEmpty() && System.nanoTime() < deadline) Thread.sleep(20)
            assertEquals(listOf(Level.DEBUG), ended().map { it.level }, "${ended()}")
        } finally {
            http.level = null
            root.detachAppender(lines)
            server.stop(0, 0)
        }
    }

    @Test
    fun `info names the api level for clients`() = apiTest { client, _ ->
        assertEquals(API_VERSION, client.get("/api/info").body<InfoDto>().apiVersion)
    }
}
