package com.mcas.server

import com.mcas.server.db.sql
import com.mcas.core.store.Sql
import com.mcas.core.api.ApiException
import com.mcas.core.store.string
import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.DrinkInput
import com.mcas.core.api.FoodInput
import com.mcas.core.api.ScheduleInput
import com.mcas.server.db.Ids
import com.mcas.core.store.Tables
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.server.importexport.ImportMode
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ImportTest {
    private val expected = mapOf(
        "containers" to 4, "drink_entries" to 970, "daily_logs" to 113, "food_items" to 20, "meal_entries" to 409,
        "tags" to 13, "day_tags" to 105, "medication_defs" to 5, "medication_entries" to 600, "night_entries" to 91,
    )

    private fun phone(path: Path, block: (Sql) -> Unit) {
        DriverManager.getConnection("jdbc:sqlite:$path").use { block(it.sql) }
    }

    private fun liveCount(services: Services, table: String): Int = services.db.read { conn ->
        conn.queryOne("SELECT COUNT(*) FROM $table WHERE deleted = 0") { it.getInt(1) }!!
    }

    @Test
    fun `app database backup imports completely`() = withServices { services, _ ->
        val report = services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        assertEquals("app-db", report.format)
        expected.forEach { (table, count) ->
            assertEquals(count, liveCount(services, table), table)
            assertEquals(count, report.tables.first { it.table == table }.inserted, "$table inserted")
        }
        assertNotNull(report.preImportBackup)
        services.db.read { conn ->
            val foods = conn.queryOne("SELECT COUNT(*) FROM meal_food_cross_ref") { it.getInt(1) }
            assertEquals(1112, foods)
            val ids = conn.query("SELECT id, date FROM daily_logs") { it.string(1) to it.string(2) }
            ids.forEach { (id, date) -> assertEquals(Ids.dailyLogId(date), id) }
            val comment = conn.queryOne("SELECT comment FROM daily_logs WHERE date = '2026-11-20'") { it.getString(1) }
            assertEquals("Viel \"Stress\", Kopfweh\nabends besser – Ärger mit Büro 😅", comment)
        }
    }

    @Test
    fun `reimporting the same backup changes nothing`() = withServices { services, _ ->
        services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        val revBefore = services.db.read { it.queryOne("SELECT MAX(rev) FROM change_log") { rs -> rs.getLong(1) } }
        val report = services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        report.tables.forEach {
            assertEquals(0, it.inserted + it.updated + it.deleted, "${it.table} should be unchanged")
        }
        assertTrue(report.conflicts.isEmpty())
        val revAfter = services.db.read { it.queryOne("SELECT MAX(rev) FROM change_log") { rs -> rs.getLong(1) } }
        assertEquals(revBefore, revAfter)
    }

    @Test
    fun `csv export imports to the same data and server csv export round-trips`() = withServices { services, dir ->
        val report = services.imports.import(Fixtures.appExport, ImportMode.MERGE)
        assertEquals("app-csv", report.format)
        expected.forEach { (table, count) -> assertEquals(count, liveCount(services, table), table) }

        val exported = dir.resolve("roundtrip.zip")
        Files.newOutputStream(exported).use(services.exports::writeAppCsvZip)
        withServices { other, _ ->
            other.imports.import(exported, ImportMode.MERGE)
            expected.forEach { (table, count) -> assertEquals(count, liveCount(other, table), table) }
            val a = services.db.read { it.query("SELECT date, energyLevel, urinSG, comment FROM daily_logs ORDER BY date") { rs -> listOf(rs.getString(1), rs.value(2), rs.value(3), rs.getString(4)) } }
            val b = other.db.read { it.query("SELECT date, energyLevel, urinSG, comment FROM daily_logs ORDER BY date") { rs -> listOf(rs.getString(1), rs.value(2), rs.value(3), rs.getString(4)) } }
            assertEquals(a, b)
        }
        // importing the CSV and then the database backup of the same data is a no-op
        val again = services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
        again.tables.forEach { assertEquals(0, it.inserted + it.updated + it.deleted, it.table) }
    }

    @Test
    fun `web edits survive a reimport and phone edits and deletions arrive`() {
        val clock = TestClock()
        withServices(clock) { services, dir ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val catalog = services.entries.catalog()
            val tomato = catalog.foods.first { it.name == "Tomate" }
            clock.advance()
            services.entries.updateFood(tomato.id, FoodInput(name = "Tomate", category = "VEGETABLE", isHistamineRich = true, tolerance = "AVOID", histamineLevel = 3, baseRev = tomato.rev))
            val webDrink = services.entries.createDrink(DrinkInput(date = "2026-11-21", timestamp = 1_795_250_000_000, volumeMl = 250))

            // On the phone: edit one meal comment, delete one drink.
            val copy = Fixtures.appBackupCopy(dir)
            var editedMeal = ""
            var deletedDrink = ""
            phone(copy) { conn ->
                editedMeal = conn.queryOne("SELECT id FROM meal_entries ORDER BY timestamp DESC LIMIT 1 OFFSET 3") { it.getString(1) }!!
                deletedDrink = conn.queryOne("SELECT id FROM drink_entries ORDER BY timestamp DESC LIMIT 1 OFFSET 5") { it.getString(1) }!!
                conn.exec("UPDATE meal_entries SET comment = 'Reste vom Vortag', updatedAt = updatedAt + 86400000 WHERE id = ?", editedMeal)
                conn.exec("DELETE FROM drink_entries WHERE id = ?", deletedDrink)
            }
            clock.advance()
            val report = services.imports.import(copy, ImportMode.MERGE)
            assertEquals(1, report.tables.first { it.table == "drink_entries" }.deleted)
            assertEquals(1, report.tables.first { it.table == "meal_entries" }.updated)
            assertTrue(report.conflicts.isEmpty(), report.conflicts.toString())

            services.db.read { conn ->
                assertEquals("AVOID", conn.queryOne("SELECT tolerance FROM food_items WHERE id = ?", tomato.id) { it.getString(1) })
                assertEquals(3, conn.queryOne("SELECT histamineLevel FROM food_items WHERE id = ?", tomato.id) { it.getInt(1) })
                assertEquals(0, conn.queryOne("SELECT deleted FROM drink_entries WHERE id = ?", webDrink.id) { it.getInt(1) })
                assertEquals(1, conn.queryOne("SELECT deleted FROM drink_entries WHERE id = ?", deletedDrink) { it.getInt(1) })
                assertEquals("Reste vom Vortag", conn.queryOne("SELECT comment FROM meal_entries WHERE id = ?", editedMeal) { it.getString(1) })
            }
        }
    }

    @Test
    fun `conflicting edits are reported and a web edit blocks a phone deletion`() {
        val clock = TestClock()
        withServices(clock) { services, dir ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val day = services.days.detail("2026-11-19")
            val both = day.drinks[0]
            val keep = day.drinks[1]
            clock.advance()
            services.entries.updateDrink(both.id, DrinkInput(both.date, both.timestamp, both.containerId, both.volumeMl, comment = "web", baseRev = both.rev))
            services.entries.updateDrink(keep.id, DrinkInput(keep.date, keep.timestamp, keep.containerId, keep.volumeMl, comment = "web keeps me", baseRev = keep.rev))

            val copy = Fixtures.appBackupCopy(dir)
            phone(copy) { conn ->
                conn.exec("UPDATE drink_entries SET comment = 'phone', updatedAt = ? WHERE id = ?", clock.now() + 60_000, both.id)
                conn.exec("DELETE FROM drink_entries WHERE id = ?", keep.id)
            }
            val report = services.imports.import(copy, ImportMode.MERGE)
            val kinds = report.conflicts.associate { it.id to it.kind }
            assertEquals("changed_on_both_sides", kinds[both.id])
            assertEquals("deleted_on_phone_changed_on_server", kinds[keep.id])
            services.db.read { conn ->
                assertEquals("phone", conn.queryOne("SELECT comment FROM drink_entries WHERE id = ?", both.id) { it.getString(1) })
                assertEquals(0, conn.queryOne("SELECT deleted FROM drink_entries WHERE id = ?", keep.id) { it.getInt(1) })
            }
        }
    }

    @Test
    fun `an older backup is rejected unless forced`() {
        val clock = TestClock()
        withServices(clock) { services, dir ->
            val newer = Fixtures.appBackupCopy(dir)
            phone(newer) { conn ->
                conn.exec("UPDATE daily_logs SET comment = 'later', updatedAt = updatedAt + 3600000 WHERE date = '2026-11-20'")
            }
            services.imports.import(newer, ImportMode.MERGE)
            val error = assertFailsWith<ApiException> { services.imports.import(Fixtures.appBackup, ImportMode.MERGE) }
            assertEquals("backup_older", error.code)
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE, force = true)
        }
    }

    @Test
    fun `replace makes the server equal to the backup but keeps server-only fields`() {
        val clock = TestClock()
        withServices(clock) { services, _ ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val tomato = services.entries.catalog().foods.first { it.name == "Tomate" }
            clock.advance()
            services.entries.updateFood(tomato.id, FoodInput(name = "Tomate", category = "VEGETABLE", tolerance = "AVOID", baseRev = tomato.rev))
            val webDrink = services.entries.createDrink(DrinkInput(date = "2026-11-21", timestamp = 1_795_250_000_000, volumeMl = 250))
            val report = services.imports.import(Fixtures.appBackup, ImportMode.REPLACE)
            assertEquals(1, report.tables.first { it.table == "drink_entries" }.deleted)
            services.db.read { conn ->
                assertEquals(1, conn.queryOne("SELECT deleted FROM drink_entries WHERE id = ?", webDrink.id) { it.getInt(1) })
                assertEquals("AVOID", conn.queryOne("SELECT tolerance FROM food_items WHERE id = ?", tomato.id) { it.getString(1) })
            }
        }
    }

    @Test
    fun `a tag deleted on the phone comes back archived while a kept day tag still uses it`() {
        val clock = TestClock()
        withServices(clock) { services, dir ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val flush = services.entries.catalog().tags.first { it.name == "Flush" }
            val dayTag = services.db.read { conn ->
                conn.queryOne("SELECT id, rev, date, timestamp FROM day_tags WHERE tagId = ? LIMIT 1", flush.id) {
                    listOf(it.getString(1), it.getLong(2), it.getString(3), it.getLong(4))
                }!!
            }
            clock.advance()
            services.entries.updateDayTag(
                dayTag[0] as String,
                com.mcas.core.api.DayTagInput(dayTag[2] as String, flush.id, dayTag[3] as Long, "nach Pizza", baseRev = dayTag[1] as Long),
            )
            val copy = Fixtures.appBackupCopy(dir)
            phone(copy) { conn ->
                conn.exec("PRAGMA foreign_keys = ON")
                conn.exec("DELETE FROM tags WHERE id = ?", flush.id)
            }
            services.imports.import(copy, ImportMode.MERGE)
            services.db.read { conn ->
                val tag = conn.queryOne("SELECT deleted, isActive FROM tags WHERE id = ?", flush.id) { it.getInt(1) to it.getInt(2) }
                assertEquals(0 to 0, tag)
                assertEquals(0, conn.queryOne("SELECT deleted FROM day_tags WHERE id = ?", dayTag[0]) { it.getInt(1) })
                val otherFlush = conn.queryOne("SELECT COUNT(*) FROM day_tags WHERE tagId = ? AND deleted = 0", flush.id) { it.getInt(1) }
                assertEquals(1, otherFlush)
            }
        }
    }

    @Test
    fun `foods and medications used by challenges or phases survive phone deletions, replace leaves both alone`() {
        val clock = TestClock()
        withServices(clock) { services, dir ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val catalog = services.entries.catalog()
            val gurke = catalog.foods.single { it.name == "Gurke" }.id
            val ketotifen = catalog.medications.single { it.name == "Ketotifen" }.id
            val phase = services.schedules.create(ScheduleInput(ketotifen, "2026-11-01", null, 1.0, 2))
            val challenge = services.challenges.create(ChallengeInput(gurke, "2026-12-01", "PLANNED", 72, listOf(ChallengeStepDto(0, "3 Scheiben"))))
            clock.advance()
            val copy = Fixtures.appBackupCopy(dir)
            phone(copy) { conn ->
                conn.exec("DELETE FROM meal_food_cross_ref WHERE foodItemId = ?", gurke)
                conn.exec("DELETE FROM food_items WHERE id = ?", gurke)
                conn.exec("DELETE FROM medication_defs WHERE id = ?", ketotifen)
            }
            services.imports.import(copy, ImportMode.MERGE)
            services.db.read { conn ->
                assertEquals(0 to 0, conn.queryOne("SELECT deleted, isActive FROM food_items WHERE id = ?", gurke) { it.getInt(1) to it.getInt(2) })
                assertEquals(0 to 0, conn.queryOne("SELECT deleted, isActive FROM medication_defs WHERE id = ?", ketotifen) { it.getInt(1) to it.getInt(2) })
            }
            services.imports.import(Fixtures.appBackup, ImportMode.REPLACE)
            assertEquals(listOf(challenge.id), services.challenges.list().map { it.id })
            assertEquals(listOf(phase.id), services.entries.schedules().map { it.id })
        }
    }

    /** An app-format file with old records only, like a converted spreadsheet. */
    private fun legacyFile(dir: Path): Path {
        val file = Fixtures.appBackupCopy(dir)
        phone(file) { conn ->
            listOf(
                "meal_food_cross_ref", "day_tags", "medication_entries", "drink_entries", "meal_entries",
                "night_entries", "daily_logs", "tags", "medication_defs", "containers", "food_items",
            ).forEach { conn.exec("DELETE FROM $it") }
            val t = 1_709_290_000_000L
            conn.exec("INSERT INTO tags VALUES ('old-stress', ' stress ', 'TRIGGER', NULL, 0, $t, $t, 0)")
            conn.exec("INSERT INTO tags VALUES ('old-storm', 'Gewitter', 'ENVIRONMENT', NULL, 0, $t, $t, 0)")
            conn.exec("INSERT INTO medication_defs VALUES ('old-famo', 'Famotidin', 'mg', 20, 0, 1, $t, $t, 0)")
            conn.exec("INSERT INTO medication_defs VALUES ('old-bila', 'Bilastin', 'mg', 20, 0, 1, $t, $t, 0)")
            conn.exec("INSERT INTO containers VALUES ('old-glass', 'Glas', 250, 0, 1, $t, $t, 0)")
            conn.exec("INSERT INTO containers VALUES ('old-glass-big', 'Glas', 330, 0, 1, $t, $t, 0)")
            conn.exec("INSERT INTO food_items VALUES ('old-rice', 'reis', 0, 0, 'GRAIN', $t, $t, 0)")
            conn.exec("INSERT INTO daily_logs VALUES ('random', '2024-03-01', 80.2, NULL, 1, NULL, NULL, NULL, NULL, 'alt', $t, $t, 0)")
            conn.exec("INSERT INTO drink_entries VALUES ('old-d1', '2024-03-01', $t, 'old-glass', 250, 0, NULL, $t, $t, 0)")
            conn.exec("INSERT INTO drink_entries VALUES ('old-d2', '2024-03-01', $t, 'old-glass-big', 330, 0, NULL, $t, $t, 0)")
            conn.exec("INSERT INTO day_tags VALUES ('old-dt1', '2024-03-01', 'old-stress', NULL, NULL, $t, $t, 0)")
            conn.exec("INSERT INTO day_tags VALUES ('old-dt2', '2024-03-01', 'old-storm', NULL, NULL, $t, $t, 0)")
            conn.exec("INSERT INTO medication_entries VALUES ('old-m1', '2024-03-01', $t, 'old-famo', 20, NULL, $t, $t, 0)")
            conn.exec("INSERT INTO medication_entries VALUES ('old-m2', '2024-03-01', $t, 'old-bila', 20, NULL, $t, $t, 0)")
            conn.exec("INSERT INTO meal_entries VALUES ('old-meal', '2024-03-01', $t, 'LARGE', 'Reispfanne', $t, $t, 0)")
            conn.exec("INSERT INTO meal_food_cross_ref VALUES ('old-meal', 'old-rice')")
        }
        return file
    }

    @Test
    fun `add inserts old records, reuses catalog entries by name and survives later phone imports`() {
        val clock = TestClock()
        withServices(clock) { services, dir ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val catalog = services.entries.catalog()
            val stress = catalog.tags.first { it.name == "Stress" }.id
            val famotidin = catalog.medications.first { it.name == "Famotidin" }.id
            val glass = catalog.containers.first { it.name == "Glas" }.id
            val rice = catalog.foods.first { it.name == "Reis" }.id
            clock.advance()

            val report = services.imports.import(legacyFile(dir), ImportMode.ADD)
            assertEquals("add", report.mode)
            val stats = report.tables.associateBy { it.table }
            assertEquals(1, stats.getValue("tags").inserted)
            assertEquals(1, stats.getValue("tags").unchanged)
            assertEquals(1, stats.getValue("containers").inserted)
            assertEquals(2, stats.getValue("drink_entries").inserted)
            assertTrue(report.tables.all { it.updated == 0 && it.deleted == 0 })

            services.db.read { conn ->
                assertEquals(1, conn.queryOne("SELECT COUNT(*) FROM tags WHERE lower(trim(name)) = 'stress'") { it.getInt(1) })
                assertEquals(stress, conn.queryOne("SELECT tagId FROM day_tags WHERE id = 'old-dt1'") { it.getString(1) })
                assertEquals(famotidin, conn.queryOne("SELECT medicationDefId FROM medication_entries WHERE id = 'old-m1'") { it.getString(1) })
                assertEquals(glass, conn.queryOne("SELECT containerId FROM drink_entries WHERE id = 'old-d1'") { it.getString(1) })
                assertEquals("old-glass-big", conn.queryOne("SELECT containerId FROM drink_entries WHERE id = 'old-d2'") { it.getString(1) })
                assertEquals(rice, conn.queryOne("SELECT foodItemId FROM meal_food_cross_ref WHERE mealEntryId = 'old-meal'") { it.getString(1) })
                assertEquals(Ids.dailyLogId("2024-03-01"), conn.queryOne("SELECT id FROM daily_logs WHERE date = '2024-03-01'") { it.getString(1) })
                assertEquals(0, conn.queryOne("SELECT COUNT(*) FROM import_base WHERE rowId LIKE 'old-%'") { it.getInt(1) })
            }

            // A newer phone backup must neither be rejected as older nor tombstone the added rows.
            val phoneBackup = Fixtures.appBackupCopy(dir)
            phone(phoneBackup) { conn ->
                conn.exec("UPDATE daily_logs SET comment = 'later', updatedAt = updatedAt + 3600000 WHERE date = '2026-11-20'")
            }
            clock.advance()
            val merge = services.imports.import(phoneBackup, ImportMode.MERGE)
            assertTrue(merge.tables.all { it.deleted == 0 }, merge.tables.toString())
            listOf("drink_entries", "day_tags", "medication_entries", "meal_entries", "tags", "medication_defs").forEach { table ->
                services.db.read { conn ->
                    val dead = conn.queryOne("SELECT COUNT(*) FROM $table WHERE id LIKE 'old-%' AND deleted = 1") { it.getInt(1) }
                    assertEquals(0, dead, table)
                }
            }
            assertEquals(1, liveCount(services, "daily_logs") - expected.getValue("daily_logs"))
        }
    }

    @Test
    fun `add never changes existing rows and is idempotent`() {
        val clock = TestClock()
        withServices(clock) { services, dir ->
            services.imports.import(Fixtures.appBackup, ImportMode.MERGE)
            val changedPhone = Fixtures.appBackupCopy(dir)
            phone(changedPhone) { conn ->
                conn.exec("UPDATE daily_logs SET comment = 'phone edit', updatedAt = updatedAt + 3600000 WHERE date = '2026-11-20'")
            }
            clock.advance()
            val report = services.imports.import(changedPhone, ImportMode.ADD)
            assertTrue(report.tables.all { it.inserted == 0 && it.updated == 0 && it.deleted == 0 }, report.tables.toString())
            services.db.read { conn ->
                val comment = conn.queryOne("SELECT comment FROM daily_logs WHERE date = '2026-11-20'") { it.getString(1) }
                assertTrue(comment != "phone edit")
            }

            val legacy = legacyFile(dir)
            services.imports.import(legacy, ImportMode.ADD)
            val revBefore = services.db.read { it.queryOne("SELECT MAX(rev) FROM change_log") { rs -> rs.getLong(1) } }
            val again = services.imports.import(legacy, ImportMode.ADD)
            assertTrue(again.tables.all { it.inserted == 0 }, again.tables.toString())
            val revAfter = services.db.read { it.queryOne("SELECT MAX(rev) FROM change_log") { rs -> rs.getLong(1) } }
            assertEquals(revBefore, revAfter)
        }
    }

    @Test
    fun `server backups are not accepted as phone imports`() = withServices { services, _ ->
        val backup = services.backups.create("manual")
        val error = assertFailsWith<ApiException> {
            services.imports.import(services.backups.resolve(backup.name), ImportMode.MERGE)
        }
        assertEquals("invalid_import", error.code)
        assertFalse(Tables.all.isEmpty())
    }
}
