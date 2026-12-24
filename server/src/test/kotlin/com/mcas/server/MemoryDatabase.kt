package com.mcas.server

import com.mcas.core.store.Migrations
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.exec
import com.mcas.server.db.execScript
import com.mcas.server.db.sql
import java.sql.DriverManager

/** A phone's database, but in memory: built by core's own schema runner, and fast enough for thousands of runs. */
class MemoryDatabase : SqlDatabase, AutoCloseable {
    private val connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    init {
        Migrations.migrate(connection.sql)
        connection.sql.exec("PRAGMA foreign_keys = ON")
    }

    override fun <T> read(block: (Sql) -> T): T = block(connection.sql)

    override fun <T> write(block: (Sql) -> T): T {
        connection.execScript("BEGIN IMMEDIATE")
        try {
            return block(connection.sql).also { connection.execScript("COMMIT") }
        } catch (t: Throwable) {
            runCatching { connection.execScript("ROLLBACK") }
            throw t
        }
    }

    override fun close() = connection.close()
}
