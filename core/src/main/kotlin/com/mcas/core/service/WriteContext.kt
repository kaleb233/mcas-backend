package com.mcas.core.service

import com.mcas.core.store.Row
import com.mcas.core.store.Sql
import com.mcas.core.store.Stored
import com.mcas.core.store.TableSpec

/**
 * What becomes of a change to a row that has changed since the person opened it. Without a [Clash] the newer edit wins
 * ([com.mcas.core.merge.ThreeWayMerge]); a phone that syncs asks the person instead (ADR 0022). Called inside the
 * write transaction.
 */
interface Clash {
    /** The fields to store for [incoming], an edit made on top of [base], while the row is now [current]. */
    fun merge(sql: Sql, spec: TableSpec, base: Row, current: Stored, incoming: Row): Row

    /** [current] was deleted while someone was editing it: whether it comes back with the edit. */
    fun returns(sql: Sql, spec: TableSpec, current: Stored): Boolean

    /** [current] is about to be deleted by someone who last saw it as [base] (null if that is not known). */
    fun deleting(sql: Sql, spec: TableSpec, base: Row?, current: Stored)
}

/**
 * How the current request writes (ADR 0018): who writes – the source recorded in `change_log`, `updatedBy` and
 * `origin` – and whether a stale `baseRev` is merged field by field (clients sending `X-Mcas-Merge: fields`) instead
 * of failing with 409. The header names live in `core` (`Protocol`). The route sets the context around the blocking
 * service call; services called directly (tests, the importer) write as the web app without merging.
 */
class WriteContext(
    val source: String = EntryService.SOURCE,
    val merge: Boolean = false,
    /** When the client made the change, on its own clock (`X-Mcas-Edited-At`). */
    private val clientEditedAt: Long? = null,
    /** The client's clock when it sent the request (`X-Mcas-Client-Time`), to correct a wrong phone clock. */
    private val clientTime: Long? = null,
    /** Only for changes sent by the sync: a deleted row may come back if the client names the rev of its deletion. */
    val revive: Boolean = false,
    /** A row that a phone sends as it keeps it: what the person had to be asked or told was settled there. */
    val pushed: Boolean = false,
    /** Set on a phone that syncs: it asks where [merge] alone would let the newer edit win. */
    val clash: Clash? = null,
) {
    /** Fields that both sides had changed; the newer change won. Sent back in `X-Mcas-Conflicts`. */
    val conflicts = mutableListOf<String>()

    /** When the change was made, on the server clock: never in the future, the request time if unknown. */
    fun editedAt(now: Long): Long {
        val edited = clientEditedAt ?: return now
        return minOf(now, edited + (clientTime?.let { now - it } ?: 0L))
    }

    companion object {
        /** The source of writes on the phone's own database (standalone, ADR 0021); paired devices write as `device:<id>`. */
        const val LOCAL = "local"

        private val local = ThreadLocal<WriteContext?>()

        val current: WriteContext get() = local.get() ?: WriteContext()

        fun <T> within(context: WriteContext, block: () -> T): T {
            val previous = local.get()
            local.set(context)
            try {
                return block()
            } finally {
                local.set(previous)
            }
        }
    }
}
