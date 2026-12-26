package com.mcas.server

import com.mcas.core.api.BackupDto
import com.mcas.core.api.ChangeEventDto
import com.mcas.core.api.DeviceDto
import com.mcas.core.api.DrinkDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.PairingCodeDto
import com.mcas.core.api.SyncPageDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.SyncPushResultDto
import com.mcas.core.api.SyncWriteDto
import com.mcas.core.service.EntryService
import com.mcas.core.service.WriteContext
import com.mcas.core.store.RowStore
import com.mcas.core.store.Seeds
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.sync.PhoneSync
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncSide
import com.mcas.core.sync.SyncTables
import com.mcas.core.sync.run
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.utils.io.readUTF8Line
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sync over HTTP (ADR 0022): what the routes add to core's `SyncService`, and a phone that uses them. */
class SyncTest {
    private class Refused(val status: HttpStatusCode, val error: String) : Exception("$status $error")

    private suspend fun ApplicationTestBuilder.pair(client: HttpClient, name: String = "Testhandy"): Pair<String, HttpClient> {
        val code = client.post("/api/devices/pairing").body<PairingCodeDto>().code
        val paired = client.post("/api/devices/pair") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("code", code); put("deviceName", name) })
        }.body<PairResultDto>()
        val device = createClient {
            install(ContentNegotiation) { json(AppJson) }
            defaultRequest {
                header("X-Requested-With", "mcas")
                header(HttpHeaders.Authorization, "Bearer ${paired.token}")
            }
        }
        return paired.deviceId to device
    }

    private suspend fun HttpClient.changes(since: Long = 0, mark: String? = null, tables: String = SyncTables.all.joinToString(",") { it.name }, limit: Int? = null): HttpResponse =
        get("/api/sync/changes") {
            parameter("since", since)
            parameter("tables", tables)
            mark?.let { parameter("mark", it) }
            limit?.let { parameter("limit", it) }
        }

    private suspend fun HttpClient.push(input: SyncPushInput): HttpResponse = post("/api/sync/push") {
        contentType(ContentType.Application.Json)
        setBody(input)
    }

    private suspend fun HttpResponse.error(): Pair<Int, String> = status.value to body<ErrorDto>().error

    private suspend inline fun <reified T> HttpResponse.ok(): T {
        if (status != HttpStatusCode.OK) throw Refused(status, body<ErrorDto>().error)
        return body()
    }

    /** A phone with its own database that syncs over [http]. */
    private class Phone(private val http: HttpClient, clock: TestClock = TestClock()) : AutoCloseable {
        private val db = MemoryDatabase()
        private val store = RowStore(clock::now)
        private val entries = EntryService(db, store)
        val sync = PhoneSync(db, store) { }

        init {
            db.write { Seeds.ensure(it, store) }
        }

        /** What the person does on the phone. */
        fun <T> edit(block: EntryService.() -> T): T =
            WriteContext.within(WriteContext(WriteContext.LOCAL, merge = true, clash = sync)) { entries.block() }

        fun drink(id: String): Stored? = db.read { store.get(it, Tables.drinkEntries, id) }

        suspend fun sync(limit: Int? = null, loseAnswer: Boolean = false): Boolean = with(SyncTest()) {
            sync.run(
                changes = { http.changes(it.since, it.mark, limit = limit).ok<SyncPageDto>() },
                push = { input ->
                    http.push(input).ok<SyncPushResultDto>().also { if (loseAnswer) throw IOException("connection lost") }
                },
            )
        }

        override fun close() = db.close()
    }

    private fun drink(ml: Int, baseRev: Long? = null, comment: String? = null) = DrinkInput("2026-11-20", 1_795_165_200_000L, volumeMl = ml, comment = comment, baseRev = baseRev)

    private suspend fun HttpClient.create(input: DrinkInput): DrinkDto = post("/api/drinks") {
        contentType(ContentType.Application.Json)
        setBody(input)
    }.body()

    private suspend fun HttpClient.update(id: String, input: DrinkInput): DrinkDto = put("/api/drinks/$id") {
        contentType(ContentType.Application.Json)
        setBody(input)
    }.ok()

    private suspend fun HttpClient.drinks(): List<DrinkDto> =
        AppJson.decodeFromJsonElement(ListSerializer(DrinkDto.serializer()), get("/api/days/2026-11-20").body<JsonObject>().getValue("drinks"))

    private suspend fun HttpClient.devices(): List<DeviceDto> = get("/api/devices").body()

    @Test
    fun `only a paired device may sync`() = apiTest { client, _ ->
        val (id, device) = pair(client)
        val mark = device.changes().ok<SyncPageDto>().mark
        assertEquals(403 to ErrorCodes.DEVICE_ONLY, client.changes().error())
        assertEquals(403 to ErrorCodes.DEVICE_ONLY, client.push(SyncPushInput(mark, emptyList())).error())
        val stranger = createClient { install(ContentNegotiation) { json(AppJson) } }
        assertEquals(HttpStatusCode.Unauthorized, stranger.changes().status)

        client.delete("/api/devices/$id")
        assertEquals(401 to ErrorCodes.DEVICE_REVOKED, device.changes().error())
        assertEquals(401 to ErrorCodes.DEVICE_REVOKED, device.push(SyncPushInput(mark, emptyList())).error())
    }

    @Test
    fun `wrong parameters and bodies are refused`() = apiTest { client, _ ->
        val (_, device) = pair(client)
        for (query in listOf("", "?since=x&tables=tags", "?since=0", "?since=0&tables=", "?since=0&tables=users", "?since=0&tables=tags&limit=x", "?since=0&tables=tags&limit=0", "?since=5&tables=tags")) {
            assertEquals(400 to ErrorCodes.VALIDATION, device.get("/api/sync/changes$query").error(), "'$query'")
        }
        val broken = device.post("/api/sync/push") { contentType(ContentType.Application.Json); setBody(buildJsonObject { put("items", 1) }) }
        assertEquals(400 to ErrorCodes.BAD_REQUEST, broken.error())
    }

    @Test
    fun `a phone loads everything, sends its own and learns what the web changes`() = apiTest { client, services ->
        val (id, http) = pair(client)
        Phone(http).use { phone ->
            repeat(3) { client.create(drink(100 + it)) }
            val own = phone.edit { createDrink(drink(300, comment = "unterwegs")) }
            assertNull(client.devices().single().lastSyncAt)
            assertTrue(phone.sync(limit = 2))
            assertEquals(listOf(100, 101, 102, 300), client.drinks().map { it.volumeMl }.sorted())
            assertNotNull(client.devices().single().lastSyncAt)

            // Both change the same row, each something else.
            val there = client.drinks().single { it.id == own.id }
            client.update(own.id, drink(350, there.rev, comment = "unterwegs"))
            phone.edit { updateDrink(own.id, drink(300, phone.drink(own.id)!!.rev, comment = "Tee")) }
            phone.sync()
            val merged = client.drinks().single { it.id == own.id }
            assertEquals(350 to "Tee", merged.volumeMl to merged.comment)
            assertEquals(350L, phone.drink(own.id)!!.data["volumeMl"])
            assertEquals("device:$id", services.db.read { services.store.get(it, Tables.drinkEntries, own.id) }!!.updatedBy)

            // And now the same: the server keeps its value until the person has chosen.
            client.update(own.id, drink(400, merged.rev, comment = "Tee"))
            phone.edit { updateDrink(own.id, drink(200, phone.drink(own.id)!!.rev, comment = "Tee")) }
            phone.sync()
            assertEquals(400, client.drinks().single { it.id == own.id }.volumeMl)
            assertEquals(setOf("volumeMl"), phone.sync.issues().single().fields)
            phone.sync.answer("drink_entries", own.id, SyncAnswer.Fields(mapOf("volumeMl" to SyncSide.PHONE)))
            phone.sync()
            assertEquals(200, client.drinks().single { it.id == own.id }.volumeMl)
            assertEquals(emptyList(), phone.sync.issues().map { it.id })
        }
    }

    @Test
    fun `an answer that got lost makes no second entry`() = apiTest { client, _ ->
        val (_, http) = pair(client)
        Phone(http).use { phone ->
            val own = phone.edit { createDrink(drink(300)) }
            runCatching { phone.sync(loseAnswer = true) }
            assertEquals(listOf(300), client.drinks().map { it.volumeMl })
            phone.edit { updateDrink(own.id, drink(310, phone.drink(own.id)!!.rev)) }
            phone.sync()
            assertEquals(listOf(own.id to 310), client.drinks().map { it.id to it.volumeMl })
            assertEquals(emptyList(), phone.sync.issues().map { it.id })
        }
    }

    @Test
    fun `a backup is made before a device sends its data for the first time`() = apiTest { client, services ->
        suspend fun kinds() = client.get("/api/backups").body<List<BackupDto>>().map { it.kind }
        val (_, http) = pair(client)
        client.create(drink(100))
        Phone(http).use { phone ->
            phone.sync()
            assertEquals(emptyList(), kinds(), "loading changes nothing")
            // A request that writes nothing needs no backup either.
            val mark = phone.sync.begin().mark!!
            http.push(SyncPushInput(mark, emptyList())).ok<SyncPushResultDto>()
            assertEquals(409 to ErrorCodes.EPOCH_CHANGED, http.push(SyncPushInput("other", listOf(SyncWriteDto("tags", "x", 0)))).error())
            assertEquals(emptyList(), kinds())

            phone.edit { createDrink(drink(200)) }
            phone.sync()
            assertEquals(listOf("pre-sync"), kinds())
            phone.edit { createDrink(drink(300)) }
            phone.sync()
            assertEquals(listOf("pre-sync"), kinds(), "once per device")

            // The backup has what was there before.
            val name = client.get("/api/backups").body<List<BackupDto>>().single().name
            val staged = Files.createTempFile("restore-", ".db")
            Files.copy(services.backups.resolve(name), staged, StandardCopyOption.REPLACE_EXISTING)
            services.backups.restore(staged)
            Files.deleteIfExists(staged)
            assertEquals(listOf(100), client.drinks().map { it.volumeMl })
        }
        val (_, other) = pair(client, "Zweites Handy")
        Phone(other).use { phone ->
            phone.edit { createDrink(drink(400)) }
            phone.sync()
        }
        assertEquals(2, kinds().count { it == "pre-sync" })
    }

    @Test
    fun `without the backup nothing is taken`() = apiTest { client, services ->
        val (_, http) = pair(client)
        services.config.backupDir.toFile().deleteRecursively()
        Files.writeString(services.config.backupDir, "not a folder")
        Phone(http).use { phone ->
            phone.edit { createDrink(drink(200)) }
            assertEquals(500, runCatching { phone.sync() }.exceptionOrNull().let { (it as Refused).status.value })
            assertEquals(emptyList(), client.drinks())
            Files.delete(services.config.backupDir)
            phone.sync()
            assertEquals(1, client.drinks().size)
        }
    }

    @Test
    fun `after a restored backup the phone waits for a decision`() = apiTest { client, services ->
        val (_, http) = pair(client)
        val kept = client.create(drink(100))
        val backup = services.backups.create("manual")
        Phone(http).use { phone ->
            val own = phone.edit { createDrink(drink(200)) }
            phone.sync()
            client.update(kept.id, drink(150, kept.rev))
            phone.sync()
            val staged = Files.createTempFile("restore-", ".db")
            Files.copy(services.backups.resolve(backup.name), staged, StandardCopyOption.REPLACE_EXISTING)
            services.backups.restore(staged)
            Files.deleteIfExists(staged)

            val refused = runCatching { phone.sync() }.exceptionOrNull() as Refused
            assertEquals(409 to ErrorCodes.EPOCH_CHANGED, refused.status.value to refused.error)
            assertNotNull(client.devices().single().lastSyncAt, "still known from before the restore")
            phone.sync.startOver()
            phone.sync()
            assertEquals(setOf(kept.id, own.id), client.drinks().map { it.id }.toSet(), "what the backup did not have is back")
            assertEquals(listOf(kept.id), phone.sync.issues().map { it.id }, "what differs is asked")
            phone.sync.answerAll(SyncSide.SERVER)
            phone.sync()
            assertEquals(100L, phone.drink(kept.id)!!.data["volumeMl"])
        }
    }

    @Test
    fun `changes of a phone reach the web app as live events`() = apiTest { client, _ ->
        val (id, http) = pair(client)
        Phone(http).use { phone ->
            phone.sync()
            client.prepareGet("/api/events").execute { response ->
                val events = response.bodyAsChannel()
                suspend fun next(name: String): String {
                    while (true) if (events.readUTF8Line() == "event: $name") return events.readUTF8Line()!!.removePrefix("data: ")
                }
                next("ready")
                phone.edit { createDrink(drink(200)) }
                phone.sync()
                val change = AppJson.decodeFromString(ChangeEventDto.serializer(), next("change"))
                assertEquals(listOf("drink_entries") to listOf("device:$id"), change.tables to change.sources)
            }
        }
    }
}
