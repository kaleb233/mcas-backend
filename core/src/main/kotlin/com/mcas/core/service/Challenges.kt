package com.mcas.core.service

import com.mcas.core.api.McasJson
import com.mcas.core.api.SyncChallengeDto
import com.mcas.core.api.SyncChallengeStepDto
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.Tables
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.core.store.string
import kotlinx.serialization.builtins.ListSerializer

/**
 * Food challenges as far as others have to know of them: what was eaten when, and how that went. Only the web app has them.
 * A phone that syncs is [told][tell] how they stand (ADR 0022): it must not let a trial begin because it has never heard of
 * what happened. There is nothing to merge and nothing to send back, so they are a note of the sync there and no rows.
 */
object Challenges {
    private const val TOLD = "challenges"
    private const val ACTIVE = "ACTIVE"
    private const val DONE = "DONE"
    private val CHALLENGES = ListSerializer(SyncChallengeDto.serializer())
    private val STEPS = ListSerializer(SyncChallengeStepDto.serializer())

    fun all(conn: Sql): List<SyncChallengeDto> = conn.query("SELECT id, foodItemId, startDate, status, steps FROM food_challenges WHERE deleted = 0 ORDER BY id") {
        val steps = runCatching { McasJson.decodeFromString(STEPS, it.string(5)) }.getOrDefault(emptyList())
        SyncChallengeDto(it.string(1), it.string(2), it.string(3), it.string(4), steps)
    } + remembered(conn)

    private fun told(conn: Sql): List<SyncChallengeDto>? =
        conn.queryOne("SELECT value FROM sync_state WHERE key = ?", TOLD) { it.string(1) }?.let { McasJson.decodeFromString(CHALLENGES, it) }

    /** What went wrong is still known when the sync has ended; whether one goes on, nobody says any more. */
    private fun remembered(conn: Sql): List<SyncChallengeDto> =
        told(conn).orEmpty().let { all -> if (SyncZone.isActive(conn)) all else all.map { if (it.status == ACTIVE) it.copy(status = DONE) else it } }

    /** On a phone: how the server's [challenges] stand now, all of them. Returns whether that is anything new; then the app hears of it. */
    fun tell(conn: Sql, store: RowStore, challenges: List<SyncChallengeDto>): Boolean {
        if (told(conn).orEmpty() == challenges) return false
        conn.exec(
            "INSERT INTO sync_state (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", TOLD, McasJson.encodeToString(CHALLENGES, challenges),
        )
        store.announce(Tables.foodChallenges)
        return true
    }
}
