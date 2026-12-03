package com.mcas.server.db

import com.mcas.core.store.ChangeRecorder
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Committed changes for live updates (`GET /api/events`, ADR 0018). [com.mcas.core.store.RowStore.put] records each written row,
 * [Database.write] announces them after the commit – a rolled-back transaction announces nothing.
 */
class ChangeBus : ChangeRecorder {
    sealed interface Event {
        data class Changed(val rev: Long, val tables: Set<String>, val sources: Set<String>) : Event

        /** Everything may have changed (backup restored): clients reload. */
        data object Reset : Event
    }

    private val flow = MutableSharedFlow<Event>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<Event> = flow

    /** Heartbeat of idle event streams, so proxies and phones keep the connection open. */
    @Volatile
    var pingIntervalMs = 25_000L

    // Only touched inside a write transaction, which holds the database's single write lock.
    private var maxRev = 0L
    private val tables = LinkedHashSet<String>()
    private val sources = LinkedHashSet<String>()

    override fun record(table: String, rev: Long, source: String) {
        maxRev = maxOf(maxRev, rev)
        tables += table
        sources += source
    }

    fun committed() {
        if (tables.isNotEmpty()) flow.tryEmit(Event.Changed(maxRev, tables.toSet(), sources.toSet()))
        rolledBack()
    }

    fun rolledBack() {
        maxRev = 0L
        tables.clear()
        sources.clear()
    }

    fun reset() {
        flow.tryEmit(Event.Reset)
    }
}
