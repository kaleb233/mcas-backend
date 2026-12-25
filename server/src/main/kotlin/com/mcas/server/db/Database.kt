package com.mcas.server.db

import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.withLock
import kotlin.concurrent.write

/**
 * SQLite access with exactly one writer connection (transactions start with BEGIN IMMEDIATE,
 * so read-then-write never hits SQLITE_BUSY_SNAPSHOT) and a small pool of query-only readers.
 * A read/write gate lets restore swap the database file while no statement is running.
 */
class Database(
    private val dbFile: Path,
    private val readerCount: Int = 4,
    /** Told about every commit and rollback (live updates). */
    private val changes: ChangeBus? = null,
) : SqlDatabase, Closeable {
    private val log = LoggerFactory.getLogger(Database::class.java)
    private val gate = ReentrantReadWriteLock(true)
    private val writeLock = ReentrantLock(true)
    private var writer: Connection? = null
    private val readers = LinkedBlockingDeque<Connection>()

    @Volatile
    var schemaVersion: String = "0"
        private set

    val file: Path get() = dbFile

    fun start() {
        Files.createDirectories(dbFile.toAbsolutePath().parent)
        gate.write { openLocked() }
    }

    private fun url() = "jdbc:sqlite:${dbFile.toAbsolutePath()}"

    private fun config(foreignKeys: Boolean = true) = SQLiteConfig().apply {
        setJournalMode(SQLiteConfig.JournalMode.WAL)
        setSynchronous(SQLiteConfig.SynchronousMode.NORMAL)
        setBusyTimeout(15_000)
        enforceForeignKeys(foreignKeys)
    }

    private fun flyway(): Flyway = Flyway.configure()
        .dataSource(SQLiteDataSource(config(foreignKeys = false)).apply { url = url() })
        .locations("classpath:db/migration")
        .load()

    /** Whether [start] is going to change the schema of a database that is there already; this only looks. */
    fun needsUpdate(): Boolean {
        if (!Files.exists(dbFile)) return false
        val info = flyway().info()
        return info.current() != null && info.pending().isNotEmpty()
    }

    private fun openLocked() {
        val result = flyway().migrate()
        schemaVersion = result.targetSchemaVersion ?: result.initialSchemaVersion ?: "0"

        val newWriter = config().createConnection(url())
        newWriter.sql.query("PRAGMA foreign_key_check") { it.getString(1) }.firstOrNull()?.let {
            newWriter.close()
            error("Foreign key violations in table $it after migration")
        }
        writer = newWriter
        repeat(readerCount) {
            val reader = config().createConnection(url())
            reader.execScript("PRAGMA query_only = 1")
            readers.add(reader)
        }
        log.info("Database ready at {} (schema {})", dbFile, schemaVersion)
    }

    private fun closeLocked() {
        writer?.runCatching { close() }
        writer = null
        while (true) {
            val reader = readers.poll() ?: break
            reader.runCatching { close() }
        }
    }

    override fun <T> read(block: (Sql) -> T): T = gate.read {
        val connection = readers.poll(30, TimeUnit.SECONDS) ?: error("No database reader available")
        try {
            block(connection.sql)
        } finally {
            readers.addFirst(connection)
        }
    }

    override fun <T> write(block: (Sql) -> T): T = gate.read {
        writeLock.withLock {
            val connection = writer ?: error("Database is not open")
            connection.execScript("BEGIN IMMEDIATE")
            try {
                val result = block(connection.sql)
                connection.execScript("COMMIT")
                changes?.committed()
                result
            } catch (t: Throwable) {
                runCatching { connection.execScript("ROLLBACK") }
                changes?.rolledBack()
                throw t
            }
        }
    }

    override fun <T> steady(block: () -> T): T = gate.read(block)

    suspend fun <T> readAsync(block: (Sql) -> T): T = withContext(Dispatchers.IO) { read(block) }

    suspend fun <T> writeAsync(block: (Sql) -> T): T = withContext(Dispatchers.IO) { write(block) }

    /** Consistent snapshot copy of the live database; safe while serving (WAL). */
    fun vacuumInto(target: Path) = gate.read {
        Files.createDirectories(target.toAbsolutePath().parent)
        Files.deleteIfExists(target)
        DriverManager.getConnection(url()).use { connection ->
            val escaped = target.toAbsolutePath().toString().replace("'", "''")
            connection.execScript("VACUUM INTO '$escaped'")
        }
    }

    /**
     * Replaces the database file (restore). Blocks until running statements finish. [keep] reads the old database,
     * [finish] gets its result in a write transaction on the new one – both while the gate is closed, so no other
     * statement ever sees the new file before [finish] has committed (paired devices stay exactly as they were).
     */
    fun <T> replaceWith(source: Path, keep: (Sql) -> T, finish: (Sql, T) -> Unit) {
        val staged = dbFile.resolveSibling("${dbFile.fileName}.restore")
        Files.copy(source, staged, StandardCopyOption.REPLACE_EXISTING)
        gate.write {
            // The write lock holder may take the read lock again (ReentrantReadWriteLock), so read/write work here.
            val kept = read(keep)
            closeLocked()
            try {
                Files.move(staged, dbFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                Files.deleteIfExists(Path.of("$dbFile-wal"))
                Files.deleteIfExists(Path.of("$dbFile-shm"))
            } finally {
                openLocked()
            }
            write { sql -> finish(sql, kept) }
        }
    }

    override fun close() = gate.write { closeLocked() }
}
