package com.mcas.core.sync

import com.mcas.core.api.McasJson
import com.mcas.core.api.SyncRowDto
import com.mcas.core.store.Sql
import com.mcas.core.store.exec
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.core.store.string
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject

/** What the phone knows about one row on the server (table `sync_rows`). */
internal class Known(
    /** The server's rev of [base]; 0 without one. */
    val serverRev: Long,
    /** The row as last seen on the server. Null: never seen, or its data was replaced since. */
    val base: SyncRowDto?,
    /** The phone's rev of the row while it equals [base]. */
    val localRev: Long,
    /**
     * The versions of the row sent on top of [base] whose fate is unknown, the last one at the end. At most one of
     * them has arrived, and it can still do so: then all others are stale.
     */
    val sent: List<SyncContent>,
    /** The row was on a server whose data was replaced since: others may know it too. */
    val lost: Boolean,
    /** The person has brought back an older state of the phone, and the row with it ([SyncMemory.forget]). */
    val returned: Boolean,
)

/** An open question (table `sync_issues`): [question] about the row as a whole, and the [fields] both sides changed. */
internal class Issue(
    val table: String,
    val id: String,
    val question: SyncQuestion?,
    val fields: Set<String>,
    val code: String? = null,
    val message: String? = null,
)

/** The phone's notes about the sync: the tables `sync_rows`, `sync_issues` and `sync_state`. */
internal class SyncMemory(private val clock: () -> Long) {
    /** @property again it had been sent before, and the fate of that is unknown as well */
    @Serializable
    private data class Sent(val deleted: Boolean, val data: JsonObject, val again: Boolean = false)

    fun known(sql: Sql, table: SyncTable, id: String): Known? =
        sql.queryOne("SELECT serverRev, base, localRev, sent, lost FROM sync_rows WHERE tbl = ? AND rowId = ?", table.name, id) { row ->
            Known(
                serverRev = row.getLong(1),
                base = row.getString(2)?.let { McasJson.decodeFromString(SyncRowDto.serializer(), it) },
                localRev = row.getLong(3),
                sent = sent(row.getString(4)).map { SyncContent(table.read(it.data), it.deleted) },
                lost = row.getInt(5) != 0,
                returned = row.getInt(5) == RETURNED,
            )
        }

    private fun sent(text: String?): List<Sent> = text?.let { McasJson.decodeFromString(SENT, it) }.orEmpty()

    private fun changeSent(sql: Sql, table: SyncTable, id: String, change: (List<Sent>) -> List<Sent>) {
        val now = change(sent(sql.queryOne("SELECT sent FROM sync_rows WHERE tbl = ? AND rowId = ?", table.name, id) { row -> listOf(row.getString(1)) }?.single()))
        sql.exec(
            "INSERT INTO sync_rows (tbl, rowId, sent) VALUES (?, ?, ?) ON CONFLICT(tbl, rowId) DO UPDATE SET sent = excluded.sent",
            table.name, id, if (now.isEmpty()) null else McasJson.encodeToString(SENT, now),
        )
    }

    /**
     * The server's row is [base] now; [localRev] is the phone's rev if both are the same, otherwise 0. Only what this
     * version of the app keeps is noted: a field noted without a column to keep it in would look, to the version that
     * has the column, as if the person had cleared it here.
     */
    fun remember(sql: Sql, table: SyncTable, base: SyncRowDto, localRev: Long) {
        val noted = base.copy(data = JsonObject(base.data.filterKeys { it in table.fields }))
        sql.exec(
            "INSERT INTO sync_rows (tbl, rowId, serverRev, base, localRev) VALUES (?, ?, ?, ?, ?) ON CONFLICT(tbl, rowId) " +
                "DO UPDATE SET serverRev = excluded.serverRev, base = excluded.base, localRev = excluded.localRev, sent = NULL, lost = 0",
            table.name, base.id, base.rev, McasJson.encodeToString(SyncRowDto.serializer(), noted), localRev,
        )
    }

    /** The phone's row [id] at [localRev] is what the server has – unless a version of it is still under way. */
    fun inStep(sql: Sql, table: SyncTable, id: String, localRev: Long) {
        sql.exec("UPDATE sync_rows SET localRev = ? WHERE tbl = ? AND rowId = ? AND sent IS NULL", localRev, table.name, id)
    }

    /** [content] is about to leave the phone. */
    fun sending(sql: Sql, table: SyncTable, id: String, content: SyncContent) = changeSent(sql, table, id) { before ->
        val sent = Sent(content.deleted, table.write(content.fields))
        val others = before.filterNot { it.copy(again = false) == sent }
        others + sent.copy(again = others.size < before.size)
    }

    /** The server did not take what was sent last. */
    fun notTaken(sql: Sql, table: SyncTable, id: String) = changeSent(sql, table, id) { sent ->
        if (sent.lastOrNull()?.again == true) sent.dropLast(1) + sent.last().copy(again = false) else sent.dropLast(1)
    }

    /** The server's data was replaced: what was known about its rows no longer holds, only that there were such rows. */
    fun forgetServer(sql: Sql) {
        sql.exec("UPDATE sync_rows SET serverRev = 0, base = NULL, localRev = 0, sent = NULL, lost = CASE WHEN base IS NULL AND sent IS NULL THEN lost ELSE 1 END")
        sql.exec("DELETE FROM sync_issues")
    }

    /**
     * The phone has an older state again, because the person wanted that. All that is noted of rows that were in step once is that
     * nothing about them is to change without a word: also a deletion or an empty field is a difference then.
     */
    fun forget(sql: Sql) {
        sql.exec("UPDATE sync_rows SET serverRev = 0, base = NULL, localRev = 0, sent = NULL, lost = CASE WHEN base IS NULL AND sent IS NULL AND lost = 0 THEN 0 ELSE $RETURNED END")
        sql.exec("DELETE FROM sync_issues")
    }

    fun issue(sql: Sql, table: SyncTable, id: String): Issue? = issues(sql, "WHERE tbl = ? AND rowId = ?", table.name, id).firstOrNull()

    fun issues(sql: Sql): List<Issue> = issues(sql, "ORDER BY at, tbl, rowId")

    private fun issues(sql: Sql, rest: String, vararg args: Any?): List<Issue> =
        sql.query("SELECT tbl, rowId, kind, fields, code, message FROM sync_issues $rest", *args) {
            Issue(it.string(1), it.string(2), SyncQuestion.of(it.getString(3)), McasJson.decodeFromString(NAMES, it.string(4)).toSet(), it.getString(5), it.getString(6))
        }

    /** Stores [issue] as it is now; without a question and fields there is nothing left to ask. */
    fun save(sql: Sql, issue: Issue) {
        if (issue.question == null && issue.fields.isEmpty()) return close(sql, issue.table, issue.id)
        sql.exec(
            "INSERT INTO sync_issues (tbl, rowId, kind, fields, code, message, at) VALUES (?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT(tbl, rowId) DO UPDATE SET kind = excluded.kind, fields = excluded.fields, code = excluded.code, message = excluded.message",
            issue.table, issue.id, issue.question?.stored, McasJson.encodeToString(NAMES, issue.fields.sorted()), issue.code, issue.message, clock(),
        )
    }

    /**
     * Adds to what is open about a row: a new question about the row as a whole replaces an old one, but never the
     * fields that wait for an answer.
     */
    fun ask(sql: Sql, table: SyncTable, id: String, question: SyncQuestion?, fields: Set<String> = emptySet()) {
        val open = issue(sql, table, id)
        save(sql, Issue(table.name, id, question ?: open?.question?.takeIf { it != SyncQuestion.REJECTED }, open?.fields.orEmpty() + fields))
    }

    fun close(sql: Sql, table: String, id: String) {
        sql.exec("DELETE FROM sync_issues WHERE tbl = ? AND rowId = ?", table, id)
    }

    fun state(sql: Sql, key: String): String? = sql.queryOne("SELECT value FROM sync_state WHERE key = ?", key) { it.string(1) }

    fun setState(sql: Sql, key: String, value: String?) {
        if (value == null) {
            sql.exec("DELETE FROM sync_state WHERE key = ?", key)
        } else {
            sql.exec("INSERT INTO sync_state (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", key, value)
        }
    }

    companion object {
        private val NAMES = ListSerializer(String.serializer())
        private val SENT = ListSerializer(Sent.serializer())

        /** A value of `sync_rows.lost`; 1 is what [forgetServer] notes. */
        private const val RETURNED = 2
    }
}
