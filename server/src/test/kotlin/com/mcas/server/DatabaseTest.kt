package com.mcas.server

import com.mcas.server.db.Ids
import com.mcas.server.db.SettingsStore
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.store.query
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DatabaseTest {
    @Test
    fun `migration creates all tables`() = withServices { services, _ ->
        val tables = services.db.read { conn ->
            conn.query("SELECT name FROM sqlite_master WHERE type = 'table'") { it.getString(1) }.toSet()
        }
        Tables.all.forEach { assertTrue(it.name in tables, "missing ${it.name}") }
        listOf("meal_food_cross_ref", "change_log", "import_base", "users", "sessions", "settings", "devices", "pairing_codes").forEach {
            assertTrue(it in tables, "missing $it")
        }
        assertEquals("11", services.db.schemaVersion)
    }

    @Test
    fun `parallel writes are serialized and get unique increasing revs`() = withServices { services, _ ->
        val pool = Executors.newFixedThreadPool(8)
        val revs = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        repeat(8) { worker ->
            pool.submit {
                repeat(40) { i ->
                    services.db.write { conn ->
                        // read-then-write inside one transaction, the pattern that breaks with DEFERRED transactions
                        val count = conn.query("SELECT COUNT(*) FROM containers") { it.getLong(1) }.first()
                        val now = services.store.now()
                        val data = Values.complete(
                            Tables.containers,
                            mapOf("id" to Ids.newId(), "name" to "w$worker-$i-$count", "volumeMl" to 100),
                            null,
                            now,
                        )
                        revs += services.store.put(conn, Tables.containers, data, "test")
                    }
                }
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS))
        assertEquals(320, revs.size)
        assertEquals(320, revs.toSet().size)
        val count = services.db.read { conn -> conn.query("SELECT COUNT(*) FROM containers") { it.getLong(1) }.first() }
        assertEquals(320L, count)
    }

    @Test
    fun `a restore finishes on the new file before any other statement sees it`(): Unit = withServices { services, _ ->
        val db = services.db
        db.write { conn -> SettingsStore.put(conn, "probe", "backup") }
        val backup = Files.createTempFile("probe-", ".db")
        db.vacuumInto(backup)
        db.write { conn -> SettingsStore.put(conn, "probe", "current") }
        var seen: String? = null
        var reader: Thread? = null
        db.replaceWith(backup, keep = { conn -> SettingsStore.get(conn, "probe") }) { conn, kept ->
            assertEquals("current", kept)
            assertEquals("backup", SettingsStore.get(conn, "probe"))
            reader = thread { seen = db.read { SettingsStore.get(it, "probe") } }
            Thread.sleep(200)
            assertTrue(reader!!.isAlive, "other statements wait until the restore has finished")
            SettingsStore.put(conn, "probe", "finished")
        }
        reader!!.join(5_000)
        assertEquals("finished", seen)
        Files.deleteIfExists(backup)
    }

    @Test
    fun `daily log ids are deterministic uuid v5`() {
        val a = Ids.dailyLogId("2026-11-20")
        val b = Ids.dailyLogId("2026-11-20")
        assertEquals(a, b)
        assertEquals('5', a[14])
        assertTrue(a != Ids.dailyLogId("2026-11-21"))
    }
}
