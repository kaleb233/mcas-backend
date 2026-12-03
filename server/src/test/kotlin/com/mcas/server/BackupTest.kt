package com.mcas.server

import com.mcas.core.store.exec
import com.mcas.server.db.sql
import com.mcas.server.backup.BackupService
import com.mcas.server.db.SettingsStore
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.server.importexport.ImportMode
import java.nio.file.Files
import java.sql.DriverManager
import java.time.ZoneId
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BackupTest {
    @Test
    fun `backup is a readable sqlite copy and restore brings the old state back`() {
        val clock = TestClock()
        withServices(clock) { services, _ ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val backup = services.backups.create("manual")
            val file = services.backups.resolve(backup.name)
            val drinks = DriverManager.getConnection("jdbc:sqlite:$file").use { conn ->
                conn.sql.queryOne("SELECT COUNT(*) FROM drink_entries") { it.getInt(1) }
            }
            assertEquals(970, drinks)

            val epochBefore = services.db.read { SettingsStore.get(it, SettingsStore.SERVER_EPOCH) }
            services.db.write { it.exec("UPDATE drink_entries SET deleted = 1") }
            clock.advance(5_000)
            services.backups.restore(file)
            val live = services.db.read { conn -> conn.queryOne("SELECT COUNT(*) FROM drink_entries WHERE deleted = 0") { it.getInt(1) } }
            assertEquals(970, live)
            val epochAfter = services.db.read { SettingsStore.get(it, SettingsStore.SERVER_EPOCH) }
            assertNotEquals(epochBefore, epochAfter)
            assertTrue(services.backups.list().any { it.kind == "pre-restore" })
        }
    }

    @Test
    fun `retention keeps daily, weekly and monthly auto backups`() {
        val clock = TestClock(1_700_000_000_000L)
        withServices(clock) { services, dir ->
            val backups = BackupService(services.db, dir.resolve("retention"), ZoneId.of("Europe/Berlin"), clock::now)
            repeat(400) {
                backups.create("auto")
                clock.advance(24L * 60 * 60 * 1000)
            }
            backups.create("manual")
            backups.applyRetention()
            val left = backups.list()
            val auto = left.filter { it.kind == "auto" }
            assertTrue(auto.size in 20..34, "kept ${auto.size} auto backups")
            assertEquals(1, left.count { it.kind == "manual" })
            assertEquals(left.size, dir.resolve("retention").listDirectoryEntries("mcas-*.db").size)
            assertTrue(Files.exists(dir))
        }
    }

    @Test
    fun `only server backups can be restored`() = withServices { services, _ ->
        val error = kotlin.runCatching { services.backups.restore(Fixtures.appBackup) }.exceptionOrNull()
        assertTrue(error is com.mcas.server.api.ApiException && error.code == "invalid_backup")
        val names = services.db.read { conn -> conn.query("SELECT name FROM sqlite_master WHERE type='table'") { it.getString(1) } }
        assertTrue("change_log" in names)
    }
}
