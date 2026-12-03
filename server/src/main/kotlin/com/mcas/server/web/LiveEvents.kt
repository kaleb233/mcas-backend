package com.mcas.server.web

import com.mcas.core.api.ChangeEventDto
import com.mcas.core.api.ReadyEventDto
import com.mcas.server.AppJson
import com.mcas.server.Services
import com.mcas.server.db.ChangeBus
import com.mcas.core.store.queryOne
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.response.header
import io.ktor.server.response.respondTextWriter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.mcas.core.api.Protocol

private const val BUNDLE_MS = 300L

/**
 * `GET /api/events`: `ready` with the newest rev, then `change` after each commit (bundled for [BUNDLE_MS]),
 * `reset` after a restore and `ping` while idle. Runs until the client goes away – or the session ends or the device
 * is disconnected: that is checked again before every event, so a revoked token hears nothing more.
 */
suspend fun ApiCall<Unit>.liveEvents(s: Services) {
    val caller = call.caller
    call.response.header(HttpHeaders.CacheControl, "no-cache")
    call.response.header("X-Accel-Buffering", "no")
    call.respondTextWriter(ContentType.Text.EventStream) {
        coroutineScope {
            val events = Channel<ChangeBus.Event>(Channel.UNLIMITED)
            val subscribed = CompletableDeferred<Unit>()
            val collector = launch {
                s.changes.events.onSubscription { subscribed.complete(Unit) }.collect { events.send(it) }
            }
            subscribed.await()
            /** Writes one event; false once the caller may no longer listen, which ends the stream. */
            fun send(name: String, data: String): Boolean {
                if (!caller.stillValid(s.auth, s.devices)) return false
                write("event: $name\ndata: $data\n\n")
                flush()
                return true
            }
            try {
                val rev = s.db.read { conn -> conn.queryOne("SELECT COALESCE(MAX(rev), 0) FROM change_log") { it.getLong(1) } } ?: 0L
                if (!send(Protocol.Events.READY, AppJson.encodeToString(ReadyEventDto.serializer(), ReadyEventDto(rev)))) return@coroutineScope
                while (true) {
                    val first = withTimeoutOrNull(s.changes.pingIntervalMs) { events.receive() }
                    if (first == null) {
                        if (!send(Protocol.Events.PING, "{}")) break
                        continue
                    }
                    var reset = first is ChangeBus.Event.Reset
                    var maxRev = 0L
                    val tables = sortedSetOf<String>()
                    val sources = sortedSetOf<String>()
                    fun add(event: ChangeBus.Event) = when (event) {
                        is ChangeBus.Event.Changed -> {
                            maxRev = maxOf(maxRev, event.rev)
                            tables += event.tables
                            sources += event.sources
                        }
                        ChangeBus.Event.Reset -> reset = true
                    }
                    add(first)
                    val until = System.currentTimeMillis() + BUNDLE_MS
                    while (true) {
                        val left = until - System.currentTimeMillis()
                        val next = if (left > 0) withTimeoutOrNull(left) { events.receive() } else null
                        add(next ?: break)
                    }
                    val sent = if (reset) {
                        send(Protocol.Events.RESET, "{}")
                    } else {
                        send(Protocol.Events.CHANGE, AppJson.encodeToString(ChangeEventDto.serializer(), ChangeEventDto(maxRev, tables.toList(), sources.toList())))
                    }
                    if (!sent) break
                }
            } finally {
                collector.cancel()
            }
        }
    }
}
