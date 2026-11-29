package com.mcas.server.api

/**
 * How the current request writes (ADR 0018): who writes – the source recorded in `change_log`, `updatedBy` and
 * `origin` – and whether a stale `baseRev` is merged field by field (clients sending `X-Mcas-Merge: fields`) instead
 * of failing with 409. The route sets it around the blocking service call; services called directly (tests, the
 * importer) write as the web app without merging.
 */
class WriteContext(
    val source: String = EntryService.SOURCE,
    val merge: Boolean = false,
    /** When the client made the change, on its own clock (`X-Mcas-Edited-At`). */
    private val clientEditedAt: Long? = null,
    /** The client's clock when it sent the request (`X-Mcas-Client-Time`), to correct a wrong phone clock. */
    private val clientTime: Long? = null,
) {
    /** Fields that both sides had changed; the newer change won. Sent back in `X-Mcas-Conflicts`. */
    val conflicts = mutableListOf<String>()

    /** When the change was made, on the server clock: never in the future, the request time if unknown. */
    fun editedAt(now: Long): Long {
        val edited = clientEditedAt ?: return now
        return minOf(now, edited + (clientTime?.let { now - it } ?: 0L))
    }

    companion object {
        const val MERGE_HEADER = "X-Mcas-Merge"
        const val EDITED_AT_HEADER = "X-Mcas-Edited-At"
        const val CLIENT_TIME_HEADER = "X-Mcas-Client-Time"
        const val CONFLICTS_HEADER = "X-Mcas-Conflicts"

        /** Reported instead of field names when a delete won over changes made since the client's `baseRev`. */
        const val DELETED_AFTER_CHANGE = "deleted-after-change"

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
