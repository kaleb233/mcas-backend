package com.mcas.core.store

/**
 * The SQL that the shared logic needs, on SQLite only: the server implements it with JDBC, the phone with its bundled
 * SQLite (ADR 0021). Arguments are positional (`?`); values bind as Long, Double, String, ByteArray or null
 * ([bindable] converts the rest).
 */
interface Sql {
    /** Runs a query and maps each row while [map] sees it; the cursor must not escape [map]. */
    fun <T> select(sql: String, args: List<Any?>, map: (Cursor) -> T): List<T>

    /** Runs a statement without result rows; returns the number of changed rows. */
    fun update(sql: String, args: List<Any?>): Int

    companion object {
        /** The value as it is bound: Long, Double, String, ByteArray or null. */
        fun bindable(value: Any?): Any? = when (value) {
            null, is String, is Long, is Double, is ByteArray -> value
            is Boolean -> if (value) 1L else 0L
            is Int -> value.toLong()
            is Short -> value.toLong()
            is Byte -> value.toLong()
            is Float -> value.toDouble()
            else -> value.toString()
        }
    }
}

/**
 * The current row of a query. Columns count from 1 as in JDBC, so a query reads the same on server and phone.
 * Number getters return 0 for SQL NULL; [wasNull] tells whether the column read last was NULL.
 */
interface Cursor {
    val columnCount: Int

    fun columnLabel(index: Int): String

    /** The index of the column labelled [label]; fails if there is none. */
    fun indexOf(label: String): Int

    fun getString(index: Int): String?

    fun getLong(index: Int): Long

    fun getInt(index: Int): Int

    fun getDouble(index: Int): Double

    fun getBytes(index: Int): ByteArray?

    fun wasNull(): Boolean

    /** The stored value: Long, Double, String, ByteArray or null. */
    fun value(index: Int): Any?

    fun getString(label: String): String? = getString(indexOf(label))

    fun getLong(label: String): Long = getLong(indexOf(label))

    fun getInt(label: String): Int = getInt(indexOf(label))

    fun getDouble(label: String): Double = getDouble(indexOf(label))
}

/**
 * A database with one writer: [write] runs [block] in a transaction that starts with `BEGIN IMMEDIATE` and commits
 * when it returns (rolls back when it throws); [read] sees only committed data.
 */
interface SqlDatabase {
    fun <T> read(block: (Sql) -> T): T

    fun <T> write(block: (Sql) -> T): T

    /** Runs [block] while this stays the same database: a backup cannot be restored in between. */
    fun <T> steady(block: () -> T): T = block()
}

/** Told about every row [RowStore] writes, inside the transaction; the database announces them after the commit. */
fun interface ChangeRecorder {
    fun record(table: String, rev: Long, source: String)
}

fun <T> Sql.query(sql: String, vararg args: Any?, map: (Cursor) -> T): List<T> = select(sql, args.asList(), map)

fun <T> Sql.queryOne(sql: String, vararg args: Any?, map: (Cursor) -> T): T? = select(sql, args.asList(), map).firstOrNull()

fun Sql.exec(sql: String, vararg args: Any?): Int = update(sql, args.asList())

fun Sql.lastInsertRowId(): Long = select("SELECT last_insert_rowid()", emptyList()) { it.getLong(1) }.first()

/** The text of a column that is never NULL here. */
fun Cursor.string(index: Int): String = getString(index) ?: error("column ${columnLabel(index)} is NULL")

fun Cursor.string(label: String): String = string(indexOf(label))

fun Cursor.longOrNull(index: Int): Long? = getLong(index).takeUnless { wasNull() }

fun Cursor.longOrNull(label: String): Long? = longOrNull(indexOf(label))

fun Cursor.intOrNull(index: Int): Int? = getInt(index).takeUnless { wasNull() }

fun Cursor.doubleOrNull(index: Int): Double? = getDouble(index).takeUnless { wasNull() }

fun Cursor.doubleOrNull(label: String): Double? = doubleOrNull(indexOf(label))

/** Raw column values keyed by label; integers come back as Long, reals as Double. */
fun Cursor.toMap(): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>(columnCount)
    for (i in 1..columnCount) out[columnLabel(i)] = value(i)
    return out
}
