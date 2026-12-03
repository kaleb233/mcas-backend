package com.mcas.server.db

import com.mcas.core.store.Cursor
import com.mcas.core.store.Sql
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

/** [Sql] over a JDBC connection (xerial sqlite-jdbc). */
class JdbcSql(val connection: Connection) : Sql {
    override fun <T> select(sql: String, args: List<Any?>, map: (Cursor) -> T): List<T> =
        connection.prepareStatement(sql).use { statement ->
            statement.bindAll(args)
            statement.executeQuery().use { rs ->
                val cursor = JdbcCursor(rs)
                val out = ArrayList<T>()
                while (rs.next()) out += map(cursor)
                out
            }
        }

    override fun update(sql: String, args: List<Any?>): Int =
        connection.prepareStatement(sql).use { statement ->
            statement.bindAll(args)
            statement.executeUpdate()
        }
}

val Connection.sql: Sql get() = JdbcSql(this)

private class JdbcCursor(private val rs: ResultSet) : Cursor {
    override val columnCount: Int get() = rs.metaData.columnCount

    override fun columnLabel(index: Int): String = rs.metaData.getColumnLabel(index)

    override fun indexOf(label: String): Int = rs.findColumn(label)

    override fun getString(index: Int): String? = rs.getString(index)

    override fun getLong(index: Int): Long = rs.getLong(index)

    override fun getInt(index: Int): Int = rs.getInt(index)

    override fun getDouble(index: Int): Double = rs.getDouble(index)

    override fun getBytes(index: Int): ByteArray? = rs.getBytes(index)

    override fun wasNull(): Boolean = rs.wasNull()

    override fun value(index: Int): Any? = when (val value = rs.getObject(index)) {
        is Int -> value.toLong()
        is Float -> value.toDouble()
        else -> value
    }
}

private fun PreparedStatement.bindAll(args: List<Any?>) {
    args.forEachIndexed { index, raw ->
        val i = index + 1
        when (val value = Sql.bindable(raw)) {
            null -> setNull(i, Types.NULL)
            is String -> setString(i, value)
            is Long -> setLong(i, value)
            is Double -> setDouble(i, value)
            is ByteArray -> setBytes(i, value)
            else -> error("not bindable: ${value::class}")
        }
    }
}

fun Connection.execScript(sql: String) {
    createStatement().use { it.execute(sql) }
}
