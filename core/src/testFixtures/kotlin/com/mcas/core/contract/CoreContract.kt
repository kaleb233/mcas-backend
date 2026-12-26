package com.mcas.core.contract

import com.mcas.core.api.ApiException
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.conflict
import com.mcas.core.store.Cursor
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.doubleOrNull
import com.mcas.core.store.exec
import com.mcas.core.store.intOrNull
import com.mcas.core.store.lastInsertRowId
import com.mcas.core.store.longOrNull
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.core.store.toMap
import java.time.LocalDate
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One check of the contract. [check] gets a database of its own: migrated to the latest schema and without rows. */
class ContractCase(val name: String, val check: (SqlDatabase) -> Unit) {
    override fun toString(): String = name
}

/**
 * What core's logic needs from a SQLite behind [Sql] and [SqlDatabase] (ADR 0021). The server runs these cases with
 * JDBC on its Flyway schema, the phone with its bundled SQLite on the schema of core's runner; both must pass all of
 * them, written with kotlin.test so either test framework reports them. The cases pin down what an implementation
 * could get wrong: value types and conversions, transactions, foreign keys at commit. [scenario] then plays the
 * client scenario of the server's golden test on core's operations, which must answer and store byte for byte as
 * recorded in [TRANSCRIPT].
 */
object CoreContract {
    /** The recorded transcript on the classpath; the server's `CoreContractTest` rewrites it with UPDATE_GOLDEN=1. */
    const val TRANSCRIPT = "/contract/client-scenario.txt"

    val cases: List<ContractCase> = listOf(
        ContractCase("values keep their type and convert as in JDBC", ::valuesKeepTheirType),
        ContractCase("numbered parameters and the JSON functions core uses", ::sqlFeatures),
        ContractCase("a failed write leaves nothing behind", ::failedWritesLeaveNothing),
        ContractCase("foreign keys are checked when a write commits", ::foreignKeysAtCommit),
    )

    /** The client scenario against the recorded transcript. */
    val scenario = ContractCase("the client scenario answers and stores as recorded") { db ->
        assertEquals(recorded(), transcript(db), "core answers or stores differently on this database")
    }

    /** [cases], [scenario] and what stands out: everything a new implementation runs. */
    val all: List<ContractCase> get() = cases + scenario + FindingsContract.case

    /** The transcript as recorded on the server. */
    fun recorded(): String = resource(TRANSCRIPT)

    internal fun resource(path: String): String =
        CoreContract::class.java.getResourceAsStream(path)?.use { it.readBytes().decodeToString() } ?: error("$path is missing from the classpath")

    /** Plays the client scenario on [db] (migrated, no rows) and returns what it answered and stored. */
    fun transcript(db: SqlDatabase): String = ClientScenario(db).play()

    private fun <T> Sql.one(sql: String, vararg args: Any?, map: (Cursor) -> T): T =
        assertNotNull(queryOne(sql, *args, map = map), "no row for $sql")

    private fun valuesKeepTheirType(db: SqlDatabase) {
        val text = "Grüße 🌿 – \"zitiert\" 'auch'"
        db.write { sql ->
            sql.exec("CREATE TABLE contract_values (id INTEGER PRIMARY KEY, i INTEGER, r REAL, t TEXT, b BLOB)")
            sql.exec("INSERT INTO contract_values (i, r, t, b) VALUES (?, ?, ?, ?)", Long.MAX_VALUE, 0.1, text, byteArrayOf(0, 1, -1))
            assertEquals(1L, sql.lastInsertRowId(), "last_insert_rowid()")
            // Bound as Sql.bindable says: Boolean as 1, Int as Long, anything else as its text.
            sql.exec("INSERT INTO contract_values (i, r, t, b) VALUES (?, ?, ?, ?)", true, 3, LocalDate.of(2026, 11, 20), "")
            sql.exec("INSERT INTO contract_values (i, r, t, b) VALUES (?, ?, ?, ?)", null, null, null, null)
            assertEquals(2, sql.exec("UPDATE contract_values SET t = t WHERE i IS NOT NULL"), "changed rows")
            assertEquals(0, sql.exec("UPDATE contract_values SET t = t WHERE id = 99"), "no row changed")
        }
        db.read { sql ->
            val rows = sql.query("SELECT i, r, t, b FROM contract_values ORDER BY id") { c -> (1..4).map { c.value(it) } }
            assertEquals(listOf<Any?>(Long.MAX_VALUE, 0.1, text), rows[0].take(3))
            assertContentEquals(byteArrayOf(0, 1, -1), rows[0][3] as? ByteArray, "a BLOB comes back as ByteArray")
            assertEquals(listOf<Any?>(1L, 3.0, "2026-11-20", ""), rows[1], "REAL affinity stores 3 as 3.0")
            assertEquals(listOf<Any?>(null, null, null, null), rows[2])

            sql.one("SELECT i, r, t, b FROM contract_values WHERE id = 3") { c ->
                assertEquals(0L, c.getLong(1))
                assertTrue(c.wasNull(), "NULL read as Long")
                assertEquals(0.0, c.getDouble(2))
                assertTrue(c.wasNull(), "NULL read as Double")
                assertNull(c.getString(3))
                assertTrue(c.wasNull(), "NULL read as text")
                assertNull(c.getBytes(4))
                assertNull(c.longOrNull(1))
                assertNull(c.intOrNull(1))
                assertNull(c.doubleOrNull(2))
            }
            sql.one("SELECT i AS amount, r, t FROM contract_values WHERE id = 2") { c ->
                assertEquals(3, c.columnCount)
                assertEquals("amount", c.columnLabel(1))
                assertEquals(1, c.indexOf("amount"))
                assertEquals(3, c.indexOf("t"))
                assertFails("an unknown label") { c.indexOf("missing") }
                assertEquals("1", c.getString(1), "INTEGER read as text")
                assertFalse(c.wasNull())
                assertEquals(1.0, c.getDouble(1), "INTEGER read as Double")
                assertEquals(3L, c.getLong(2), "REAL read as Long")
                assertEquals(3, c.getInt("r"))
                assertEquals(3, c.intOrNull(2))
                assertEquals(mapOf<String, Any?>("amount" to 1L, "r" to 3.0, "t" to "2026-11-20"), c.toMap())
            }
        }
    }

    private fun sqlFeatures(db: SqlDatabase) = db.read { sql ->
        assertEquals("abab", sql.one("SELECT ?1 || ?1", "ab") { it.getString(1) }, "a numbered parameter used twice")
        assertEquals(listOf("x", "y"), sql.query("SELECT value FROM json_each(?) ORDER BY value", "[\"y\",\"x\"]") { it.getString(1) })
        assertEquals(1, sql.one("SELECT COUNT(*) FROM json_each(?) WHERE value = ?2", "[\"a\",\"b\"]", "b") { it.getInt(1) })
    }

    private fun failedWritesLeaveNothing(db: SqlDatabase) {
        val insert = "INSERT INTO containers (id, name, volumeMl, createdAt, updatedAt) VALUES (?, 'Glas', 250, 1, 1)"
        fun count() = db.read { sql -> sql.one("SELECT COUNT(*) FROM containers") { it.getInt(1) } }

        val failure = assertFailsWith<IllegalStateException> {
            db.write { sql ->
                sql.exec(insert, "c1")
                error("abort")
            }
        }
        assertEquals("abort", failure.message, "the block's own exception comes through")
        val refused = assertFailsWith<ApiException> {
            db.write { sql ->
                sql.exec(insert, "c2")
                conflict(ErrorCodes.STALE)
            }
        }
        assertEquals(409 to ErrorCodes.STALE, refused.status to refused.code)
        assertEquals(0, count(), "both writes rolled back")
        assertEquals(1, db.write { sql -> sql.exec(insert, "c3") }, "the database takes writes again")
        assertEquals(1, count())
    }

    private fun foreignKeysAtCommit(db: SqlDatabase) {
        val dayTag = "INSERT INTO day_tags (id, date, tagId, createdAt, updatedAt) VALUES ('d1', '2026-11-20', ?, 1, 1)"
        fun count() = db.read { sql -> sql.one("SELECT COUNT(*) FROM day_tags") { it.getInt(1) } }

        // The keys are deferred: the insert works, the commit fails and must roll back.
        assertFails("a day tag of a missing tag") { db.write { sql -> sql.exec(dayTag, "missing") } }
        assertEquals(0, count())
        db.write { sql ->
            sql.exec("INSERT INTO tags (id, name, createdAt, updatedAt) VALUES ('t1', 'Stress', 1, 1)")
            sql.exec(dayTag, "t1")
        }
        assertEquals(1, count(), "the next write after a failed commit")
    }
}
