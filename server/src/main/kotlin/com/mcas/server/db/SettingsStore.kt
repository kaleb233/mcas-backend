package com.mcas.server.db

import com.mcas.core.store.queryOne
import com.mcas.core.store.exec
import com.mcas.core.store.Sql

/** Small key/value store for server state (epoch, last import time, ...). */
object SettingsStore {
    const val SERVER_EPOCH = "serverEpoch"
    const val LAST_IMPORT_BACKUP_TIME = "lastImportBackupTime"
    const val LAST_IMPORT_AT = "lastImportAt"

    fun get(conn: Sql, key: String): String? =
        conn.queryOne("SELECT value FROM settings WHERE key = ?", key) { it.getString(1) }

    fun put(conn: Sql, key: String, value: String) {
        conn.exec(
            "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            key, value,
        )
    }

    fun remove(conn: Sql, key: String) {
        conn.exec("DELETE FROM settings WHERE key = ?", key)
    }

    /** Identifies this database instance; changes on restore so clients can detect rollbacks. */
    fun ensureEpoch(conn: Sql): String =
        get(conn, SERVER_EPOCH) ?: Ids.newId().also { put(conn, SERVER_EPOCH, it) }
}
