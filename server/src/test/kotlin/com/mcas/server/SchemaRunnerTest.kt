package com.mcas.server

import com.mcas.core.store.Migrations
import com.mcas.core.store.RowStore
import com.mcas.core.store.SchemaException
import com.mcas.core.store.Seeds
import com.mcas.core.store.Sql
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.server.db.sql
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The schema runner of core, which the phone uses instead of Flyway (ADR 0021). */
class SchemaRunnerTest {
    private fun <T> withFile(block: (Path) -> T): T {
        val dir = Files.createTempDirectory("mcas-schema-")
        try {
            return block(dir.resolve("phone.db"))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    private fun <T> open(file: Path, block: (Sql) -> T): T =
        DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { block(it.sql) }

    /** Tables, indexes and their SQL as SQLite stored them, without Flyway's own bookkeeping table. */
    private fun schema(sql: Sql): List<String> =
        sql.query("SELECT type, name, tbl_name, sql FROM sqlite_master WHERE tbl_name <> 'flyway_schema_history' ORDER BY type, name") {
            listOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4)).joinToString(" | ")
        }

    @Test
    fun `the runner builds exactly the schema Flyway builds on the server`(): Unit = withServices { services, _ ->
        val server = open(services.config.dbFile) { schema(it) }
        val phone = withFile { file -> open(file) { sql -> Migrations.migrate(sql); schema(sql) } }
        assertTrue(server.size > 40, "too few objects: ${server.size}")
        assertEquals(server, phone)
        // Also catches a script that changes only data, which the schema would not show.
        val applied = open(services.config.dbFile) { sql ->
            sql.query("SELECT script FROM flyway_schema_history WHERE type = 'SQL' AND success = 1 ORDER BY installed_rank") {
                it.getString(1)
            }
        }
        assertEquals(Migrations.SCRIPTS, applied, "Flyway and Migrations.SCRIPTS run the same scripts in the same order")
    }

    @Test
    fun `a fresh database is marked and at the latest version`(): Unit = withFile { file ->
        open(file) { sql ->
            assertEquals(0, Migrations.check(sql))
            sql.exec("PRAGMA foreign_keys = ON")
            Migrations.migrate(sql)
            assertEquals(Migrations.LATEST, Migrations.version(sql))
            assertEquals(Migrations.APPLICATION_ID, Migrations.applicationId(sql))
            assertEquals(1, sql.queryOne("PRAGMA foreign_keys") { it.getInt(1) }, "foreign keys are on again")
            Migrations.migrate(sql)
            assertEquals(Migrations.LATEST, Migrations.version(sql))
        }
    }

    @Test
    fun `every older version upgrades to the latest schema`(): Unit = withFile { reference ->
        val latest = open(reference) { sql -> Migrations.migrate(sql); schema(sql) }
        for (version in 1 until Migrations.LATEST) {
            withFile { file ->
                open(file) { sql ->
                    Migrations.migrate(sql, version)
                    assertEquals(version, Migrations.version(sql))
                    // Columns of version 1, so the rows fit every version.
                    sql.exec("INSERT INTO tags (id, name, createdAt, updatedAt, rev) VALUES ('tag', 'Stress', 1, 1, 1)")
                    sql.exec("INSERT INTO food_items (id, name, createdAt, updatedAt, rev) VALUES ('food', 'Reis', 1, 1, 2)")
                }
                open(file) { sql ->
                    Migrations.migrate(sql)
                    assertEquals(latest, schema(sql), "from version $version")
                    assertEquals(listOf("food", "tag"), sql.query("SELECT id FROM food_items UNION ALL SELECT id FROM tags ORDER BY 1") { it.getString(1) })
                    Seeds.ensure(sql, RowStore({ 0L }))
                    assertTrue(sql.queryOne("SELECT COUNT(*) FROM symptom_defs") { it.getInt(1) }!! > 0, "seeds after the upgrade")
                }
            }
        }
    }

    @Test
    fun `a newer schema is refused and left alone`(): Unit = withFile { file ->
        open(file) { sql ->
            Migrations.migrate(sql)
            sql.exec("PRAGMA user_version = ${Migrations.LATEST + 1}")
            val error = assertFailsWith<SchemaException.Newer> { Migrations.migrate(sql) }
            assertEquals(Migrations.LATEST + 1, error.found)
            assertEquals(Migrations.LATEST + 1, Migrations.version(sql))
        }
    }

    @Test
    fun `server databases and other files are refused`() {
        withServices { services, _ ->
            open(services.config.dbFile) { sql -> assertFailsWith<SchemaException.Foreign> { Migrations.migrate(sql) } }
        }
        withFile { file ->
            open(file) { sql ->
                sql.exec("PRAGMA application_id = 1234")
                assertFailsWith<SchemaException.Foreign> { Migrations.migrate(sql) }
            }
        }
        withFile { file ->
            open(file) { sql ->
                sql.exec("CREATE TABLE notes (text TEXT)")
                assertFailsWith<SchemaException.Foreign> { Migrations.migrate(sql) }
            }
        }
    }

    @Test
    fun `rows that break a foreign key fail the upgrade and keep the version`(): Unit = withFile { file ->
        open(file) { sql ->
            Migrations.migrate(sql, Migrations.LATEST - 1)
            sql.exec("PRAGMA foreign_keys = OFF")
            sql.exec(
                "INSERT INTO day_tags (id, date, tagId, createdAt, updatedAt, rev, deleted) VALUES ('t1', '2026-11-20', 'missing', 0, 0, 1, 0)",
            )
            assertFailsWith<SchemaException.Broken> { Migrations.migrate(sql) }
            assertEquals(Migrations.LATEST - 1, Migrations.version(sql))
            assertEquals(0, sql.queryOne("PRAGMA foreign_keys") { it.getInt(1) }, "the setting from before")
        }
    }
}
