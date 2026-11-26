package com.mcas.server.db

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

fun PreparedStatement.bindAll(args: List<Any?>) {
    args.forEachIndexed { index, value ->
        val i = index + 1
        when (value) {
            null -> setNull(i, Types.NULL)
            is String -> setString(i, value)
            is Boolean -> setInt(i, if (value) 1 else 0)
            is Int -> setLong(i, value.toLong())
            is Long -> setLong(i, value)
            is Double -> setDouble(i, value)
            is Float -> setDouble(i, value.toDouble())
            is ByteArray -> setBytes(i, value)
            else -> setString(i, value.toString())
        }
    }
}

fun <T> Connection.query(sql: String, vararg args: Any?, map: (ResultSet) -> T): List<T> =
    prepareStatement(sql).use { statement ->
        statement.bindAll(args.toList())
        statement.executeQuery().use { rs ->
            val out = ArrayList<T>()
            while (rs.next()) out += map(rs)
            out
        }
    }

fun <T> Connection.queryOne(sql: String, vararg args: Any?, map: (ResultSet) -> T): T? =
    query(sql, *args, map = map).firstOrNull()

fun Connection.exec(sql: String, vararg args: Any?): Int =
    prepareStatement(sql).use { statement ->
        statement.bindAll(args.toList())
        statement.executeUpdate()
    }

fun Connection.execScript(sql: String) {
    createStatement().use { it.execute(sql) }
}

fun Connection.lastInsertRowId(): Long =
    createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) } }

/** Raw column values keyed by label; integers come back as Long, reals as Double. */
fun ResultSet.toMap(): Map<String, Any?> {
    val meta = metaData
    val out = LinkedHashMap<String, Any?>(meta.columnCount)
    for (i in 1..meta.columnCount) {
        val value = getObject(i)
        out[meta.getColumnLabel(i)] = when (value) {
            is Int -> value.toLong()
            is Float -> value.toDouble()
            else -> value
        }
    }
    return out
}

fun ResultSet.longOrNull(column: String): Long? = getLong(column).takeUnless { wasNull() }

fun ResultSet.doubleOrNull(column: String): Double? = getDouble(column).takeUnless { wasNull() }
