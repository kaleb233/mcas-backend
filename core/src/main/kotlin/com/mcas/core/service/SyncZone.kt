package com.mcas.core.service

import com.mcas.core.store.Sql
import com.mcas.core.store.exec
import com.mcas.core.store.queryOne
import com.mcas.core.store.string
import java.time.ZoneId

/**
 * What both sides of a sync conclude from the same entries and store has to come out the same (`TrialService.holdBack`). Which day
 * something lay on depends on the time zone, and that of the phone is the one of wherever it is. So for this a phone that
 * syncs goes by the zone of its server, which it [hears][tell] with every answer (ADR 0022).
 */
object SyncZone {
    private const val ZONE = "zone"

    /** The zone to go by where the clock of the wall says [own]: another one only on a phone that syncs. */
    fun of(conn: Sql, own: ZoneId): ZoneId = told(conn)?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: own

    /** Whether this is a phone that syncs. Everything the server has told it stays, but may be out of date afterwards. */
    fun isActive(conn: Sql): Boolean = conn.queryOne("SELECT 1 FROM sync_state WHERE key = 'active'") { true } == true

    private fun told(conn: Sql): String? = if (!isActive(conn)) null else conn.queryOne("SELECT value FROM sync_state WHERE key = ?", ZONE) { it.string(1) }

    fun tell(conn: Sql, zone: String) {
        conn.exec("INSERT INTO sync_state (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", ZONE, zone)
    }
}
