package com.mcas.server.db

import java.sql.Connection

/** Small key/value store for server state (epoch, last import time, ...). */
object SettingsStore {
    const val SERVER_EPOCH = "serverEpoch"
    const val LAST_IMPORT_BACKUP_TIME = "lastImportBackupTime"
    const val LAST_IMPORT_AT = "lastImportAt"

    fun get(conn: Connection, key: String): String? =
        conn.queryOne("SELECT value FROM settings WHERE key = ?", key) { it.getString(1) }

    fun put(conn: Connection, key: String, value: String) {
        conn.exec(
            "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            key, value,
        )
    }

    fun remove(conn: Connection, key: String) {
        conn.exec("DELETE FROM settings WHERE key = ?", key)
    }

    /** Identifies this database instance; changes on restore so clients can detect rollbacks. */
    fun ensureEpoch(conn: Connection): String =
        get(conn, SERVER_EPOCH) ?: Ids.newId().also { put(conn, SERVER_EPOCH, it) }
}
