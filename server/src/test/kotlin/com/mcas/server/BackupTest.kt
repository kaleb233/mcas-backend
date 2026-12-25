package com.mcas.server

import com.mcas.core.store.Migrations
import com.mcas.core.store.Sql
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.server.backup.BackupService
import com.mcas.server.config.AppConfig
import com.mcas.server.db.Database
import com.mcas.server.db.SettingsStore
import com.mcas.server.db.sql
import com.mcas.server.importexport.ImportMode
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.FlywayException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.ZoneId
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    /** The data directory of a server one version older, with one row in it. */
    private fun withOlderServer(block: (AppConfig) -> Unit) {
        val dir = Files.createTempDirectory("mcas-update-")
        try {
            val config = testConfig(dir)
            Flyway.configure().dataSource("jdbc:sqlite:${config.dbFile}", null, null).locations("classpath:db/migration")
                .target("${Migrations.LATEST - 1}").load().migrate()
            sql(config.dbFile) { it.exec("INSERT INTO tags (id, name, createdAt, updatedAt, rev) VALUES ('tag', 'Stress', 1, 1, 1)") }
            block(config)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    private fun <T> sql(file: Path, block: (Sql) -> T): T = DriverManager.getConnection("jdbc:sqlite:$file").use { block(it.sql) }

    private fun version(file: Path) =
        sql(file) { sql -> sql.queryOne("SELECT MAX(CAST(version AS INTEGER)) FROM flyway_schema_history") { it.getInt(1) } }

    private fun tags(file: Path) = sql(file) { sql -> sql.query("SELECT name FROM tags ORDER BY name") { it.getString(1) } }

    private fun files(config: AppConfig) = config.backupDir.listDirectoryEntries().map { it.name }

    @Test
    fun `an update backs up the database before it changes it`() = withOlderServer { config ->
        val clock = TestClock()
        val services = Services(config, clock::now).start()
        try {
            val backup = services.backups.list().single()
            assertEquals("pre-update", backup.kind)
            val file = services.backups.resolve(backup.name)
            assertEquals(Migrations.LATEST - 1, version(file))
            assertEquals(listOf("Stress"), tags(file))
            assertEquals(Migrations.LATEST, version(config.dbFile))
            assertEquals(listOf("Stress"), tags(config.dbFile))

            // It can be restored like any other, and is brought up to date then.
            services.db.write { it.exec("UPDATE tags SET name = 'Hitze' WHERE id = 'tag'") }
            clock.advance(5_000)
            services.backups.restore(file)
            assertEquals(listOf("Stress"), services.db.read { sql -> sql.query("SELECT name FROM tags") { it.getString(1) } })
            assertEquals("${Migrations.LATEST}", services.db.schemaVersion)
        } finally {
            services.close()
        }
        val before = files(config)
        Services(config, clock::now).start().close()
        assertEquals(before, files(config), "nothing to change, nothing to back up")
    }

    @Test
    fun `a new server has nothing to back up`() = withServices { services, _ ->
        assertEquals(emptyList(), services.backups.list())
    }

    @Test
    fun `without a backup an update changes nothing`() = withOlderServer { config ->
        Files.writeString(config.backupDir, "a file where the folder should be")
        val error = assertFailsWith<IllegalStateException> { Services(config).start() }
        assertTrue("backup before the update failed" in error.message.orEmpty(), error.message)
        assertEquals(Migrations.LATEST - 1, version(config.dbFile))
        assertEquals(listOf("Stress"), tags(config.dbFile))
    }

    @Test
    fun `an update that fails over and over keeps one backup of the same state`() = withOlderServer { config ->
        val clock = TestClock()
        // Flyway refuses to go on after a script it applied has changed.
        sql(config.dbFile) { it.exec("UPDATE flyway_schema_history SET checksum = 1 WHERE version = '1'") }
        fun start() {
            clock.advance(60_000)
            assertFailsWith<FlywayException> { Services(config, clock::now).start() }
        }
        repeat(3) { start() }
        assertEquals(1, files(config).size)
        // Back to the version before for a while, then the next attempt: that is another state.
        sql(config.dbFile) { it.exec("INSERT INTO tags (id, name, createdAt, updatedAt, rev) VALUES ('tag2', 'Hitze', 1, 1, 2)") }
        repeat(3) { start() }
        assertEquals(listOf(listOf("Stress"), listOf("Hitze", "Stress")), files(config).sorted().map { tags(config.backupDir.resolve(it)) })
    }

    @Test
    fun `a copy that broke off never looks like a backup`() = withServices { services, dir ->
        val folder = Files.createDirectories(dir.resolve("copies"))
        Files.writeString(folder.resolve("mcas-20261120-033000-auto.db.partial"), "half of it")
        val broken = Files.writeString(dir.resolve("broken.db"), "not a database".repeat(100))
        fun backupsOf(db: Database) = BackupService(db, folder, ZoneId.of("Europe/Berlin"))
        assertEquals(emptyList(), backupsOf(services.db).list())
        assertTrue(runCatching { backupsOf(Database(broken)).create("manual") }.isFailure)
        assertEquals(emptyList(), folder.listDirectoryEntries())
        val made = backupsOf(services.db).create("manual")
        assertEquals(listOf(made.name), folder.listDirectoryEntries().map { it.name })
    }

    @Test
    fun `only server backups can be restored`() = withServices { services, _ ->
        val error = kotlin.runCatching { services.backups.restore(Fixtures.appBackup) }.exceptionOrNull()
        assertTrue(error is com.mcas.core.api.ApiException && error.code == "invalid_backup")
        val names = services.db.read { conn -> conn.query("SELECT name FROM sqlite_master WHERE type='table'") { it.getString(1) } }
        assertTrue("change_log" in names)
    }
}
