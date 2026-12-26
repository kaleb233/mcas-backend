package com.mcas.core.sync

import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.SyncPageDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.SyncPushResultDto
import com.mcas.core.api.SyncResultDto
import com.mcas.core.api.SyncRowDto
import com.mcas.core.api.SyncWriteDto
import com.mcas.core.merge.FieldValues
import com.mcas.core.service.Challenges
import com.mcas.core.service.Clash
import com.mcas.core.service.SyncZone
import com.mcas.core.service.WriteContext
import com.mcas.core.store.References
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Sql
import com.mcas.core.store.SqlDatabase
import com.mcas.core.store.Stored
import com.mcas.core.store.TableSpec

/**
 * The phone's half of the sync (ADR 0022): takes over what the server sends, merges it with the phone's own changes,
 * keeps what the person has to decide and says what to send. The server never decides between two edits, and neither
 * does this: where both sides changed the same, the phone's value stays on the phone, the server's on the server, and
 * the row waits for an answer. Every public call is one transaction, so the app may be stopped at any time. [run]
 * puts the calls together to one sync.
 *
 * As the phone's [Clash] it also covers edits made in a form that was open while a change of the server arrived.
 *
 * [then] is called inside the transaction when everything new is there: for what follows from entries of several tables
 * and is stored (`TrialService.holdBack`). It writes as the phone does.
 */
class PhoneSync(private val db: SqlDatabase, private val store: RowStore, private val then: (Sql) -> Unit) : Clash {
    private val memory = SyncMemory(store::now)
    private val rows = PhoneRows(store)
    private val repair = PhoneRepair(store, rows, memory)

    // ---- Where it stands -----------------------------------------------------------------

    /**
     * Whether this database is synced with a server at all. Kept here and not with the pairing, so a lost pairing does
     * not quietly turn the phone into one that keeps its data to itself.
     */
    fun isActive(): Boolean = db.read { memory.state(it, ACTIVE) } == YES

    fun setActive(active: Boolean) = db.write { memory.setState(it, ACTIVE, YES.takeIf { active }) }

    /** When everything was last loaded and sent, apart from what waits for an answer (epoch ms); null if never. */
    fun lastSuccess(): Long? = db.read { memory.state(it, LAST_SUCCESS)?.toLong() }

    /** Changes that wait to be sent, [since] is when the oldest of them was made. */
    class Pending(val count: Int, val since: Long?)

    /** What waits to be sent, without what waits for an answer. */
    fun pending(): Pending = db.read { sql ->
        val times = SyncTables.all.flatMap { table ->
            listOf(false, true).flatMap { rows.times(sql, table, "${waiting(table, deleted = it)} AND i.rowId IS NULL") }
        }
        Pending(times.size, times.minOrNull())
    }

    // ---- Taking over what the server sends -----------------------------------------------

    /** Where to go on loading. [mark] identifies the server's data as last seen, null before the first page. */
    class Position(val since: Long, val mark: String?)

    /**
     * Where to go on loading. That is the beginning when this version of the app keeps more than the last one did:
     * rows loaded before lack the new fields.
     */
    fun begin(): Position = db.write { sql ->
        if (memory.state(sql, LOADED) != SyncTables.signature && memory.state(sql, LOADING) != SyncTables.signature) {
            memory.setState(sql, LOADING, SyncTables.signature)
            memory.setState(sql, CURSOR, null)
        }
        Position(memory.state(sql, CURSOR)?.toLong() ?: 0L, memory.state(sql, MARK))
    }

    /** Where the last load ended, or null if this phone knows of no server. Unlike [begin] this only looks, also on a phone that is on its own. */
    fun lastPosition(): Position? = db.read { sql -> memory.state(sql, MARK)?.let { Position(memory.state(sql, CURSOR)?.toLong() ?: 0L, it) } }

    /** Takes a page over; true if it had anything new. */
    fun take(page: SyncPageDto): Boolean = db.write { sql ->
        val again = memory.state(sql, LOADED) != SyncTables.signature
        page.timeZone?.let { SyncZone.tell(sql, it) }
        val told = page.challenges?.let { Challenges.tell(sql, store, it) } == true
        val news = page.rows.count { take(sql, it, again = again, mine = it.updatedBy == page.source) } > 0 || told
        memory.setState(sql, MARK, page.mark)
        memory.setState(sql, CURSOR, page.cursor.toString())
        memory.setState(sql, PARTIAL, YES.takeIf { page.more })
        if (!page.more) {
            memory.setState(sql, LOADED, SyncTables.signature)
            memory.setState(sql, LOADING, null)
            repair.joinByName(sql)
        }
        follow(sql)
        news
    }

    /**
     * Takes one row over: with [again] also a known one, with [own] as what the server made of the phone's last change.
     * [mine] says that this phone wrote it last.
     */
    private fun take(sql: Sql, dto: SyncRowDto, again: Boolean = false, own: Boolean = false, mine: Boolean = own): Boolean {
        val table = SyncTables.byName(dto.table) ?: return false
        val known = memory.known(sql, table, dto.id)
        if (known?.base != null && (dto.rev < known.serverRev || dto.rev == known.serverRev && !again)) return false
        val server = table.content(dto)
        val stored = rows.get(sql, table, dto.id)
        val phone = stored?.let(table::content)
        val answered = known?.sent?.lastOrNull()?.takeIf { own }
        val changedHere = phone != null && known?.localRev != stored.rev &&
            // Unchanged since it was sent: the server may have tidied it up, a text without the space at its end.
            !(answered != null && phone.sameAs(answered))
        val pasts = when {
            !changedHere -> emptyList()
            answered != null -> listOf(table.blank + answered.fields)
            else -> pasts(table, dto.id, known, server, mine)
        }
        // Deleted on the server: nothing to ask if the phone has nothing that the server did not have before. A row that
        // the person made here without knowing of the server's is news, though, whatever it says, and so is one they brought back.
        val nothingNew = phone != null && server.deleted && (
            phone.deleted || known != null && !known.returned && phone.sameFields(server, table.attachedFields) ||
                pasts.all { it != null && phone.sameFields(SyncContent(it, false), table.attachedFields) }
            )
        if (!changedHere || nothingNew) {
            val rev = if (phone != null && phone.sameAs(server)) stored.rev else rows.take(sql, table, dto, server, stored)
            memory.remember(sql, table, dto, rev)
            memory.close(sql, table.name, dto.id)
            return true
        }

        val issue = memory.issue(sql, table, dto.id)
        val merged = GroupMerge.merge(table, pasts, phone.fields, server.fields, issue?.fields.orEmpty())
        // Whether the server's row is still the one the person deleted here. If the deletion may have arrived already,
        // it is not: someone brought the row back.
        val sent = known?.sent.orEmpty()
        val stillDeleted = answered != null || sent.none { it.deleted } &&
            (mine && sent.any { it.sameAs(server, table.attachedFields) } || known?.base?.deleted != true && pasts.any { it != null && SyncContent(it, false).sameFields(server, table.attachedFields) })
        val question = when {
            server.deleted -> SyncQuestion.DELETED_ON_SERVER
            !phone.deleted -> null
            !stillDeleted -> SyncQuestion.DELETED_ON_PHONE
            issue?.question == SyncQuestion.IN_USE -> SyncQuestion.IN_USE
            issue?.question == SyncQuestion.DELETED_ON_PHONE || merged.open.isNotEmpty() -> SyncQuestion.DELETED_ON_PHONE
            else -> null
        }
        val content = SyncContent(merged.fields, phone.deleted)
        val rev = if (content.sameFields(phone)) stored.rev else rows.take(sql, table, dto, content, stored)
        memory.remember(sql, table, dto, if (content.sameAs(server)) rev else 0)
        memory.save(sql, Issue(table.name, dto.id, question, merged.open))
        return true
    }

    /**
     * The states from which the phone's and the server's version of a row may have started. Fields that a state lacks,
     * because an older version of the app stored it, count as never filled in.
     */
    private fun pasts(table: SyncTable, id: String, known: Known?, server: SyncContent, mine: Boolean): List<Row?> {
        val sent = known?.sent.orEmpty()
        // The phone's own change arrived, only the answer got lost. (Somebody else may choose the same value, too.) What
        // it said is the past, not what else the server has: an older version of the app did not know all fields, and the
        // server may have drawn its conclusions.
        if (mine) sent.firstOrNull { it.sameAs(server, table.attachedFields) }?.let { return listOf(table.blank + it.fields) }
        val base = known?.base?.let { table.blank + table.content(it).fields }
        // One of the versions sent may have arrived, and someone changed the row after that – or none did.
        val arrived = sent.map { table.blank + it.fields }
        return when {
            base != null -> arrived + listOf(base)
            // It was synced before the server's data was replaced: no telling where the server's version comes from.
            known?.lost == true -> arrived + listOf(null)
            // Both sides made the row on their own.
            table.sharedId(id) -> arrived + listOf(table.untouched(id))
            // Nobody but this phone can have created it.
            arrived.isNotEmpty() -> arrived
            else -> listOf(null)
        }
    }

    // ---- Sending -------------------------------------------------------------------------

    /**
     * The next changes to send, or null when there is nothing (more): new and changed rows, entries before the rows
     * that use them, then deletions the other way round. Left out are open questions, rows in [skip] and rows that
     * point to one that has to go first but cannot. What goes out is noted, so a lost answer does no harm.
     */
    fun batch(skip: Set<Pair<String, String>> = emptySet(), limit: Int = SyncService.MAX_PUSH): SyncPushInput? = db.write { sql ->
        val mark = memory.state(sql, MARK) ?: return@write null
        refresh(sql)
        val items = ArrayList<SyncWriteDto>()
        val included = HashSet<Pair<String, String>>()
        // Entries that a row staying behind still uses on the server: their deletion would only be refused.
        val held = HashSet<Pair<String, String>>()
        fun hold(table: SyncTable, known: Known?) {
            known?.base?.let { held += table.uses(table.content(it).fields) }
        }
        for (issue in memory.issues(sql)) SyncTables.byName(issue.table)?.let { hold(it, memory.known(sql, it, issue.id)) }

        val changed = SyncTables.all.flatMap { table -> rows.ids(sql, table, waiting(table, deleted = false)).map { table to it } }
        for ((table, id) in changed) {
            if (items.size == limit) return@write SyncPushInput(mark, items)
            val stored = rows.get(sql, table, id)!!
            val known = memory.known(sql, table, id)
            val content = table.content(stored)
            val base = known?.base?.let(table::content)
            // Changed and changed back. A version under way could still arrive, though; sending the row as it is makes
            // that one stale.
            if (base != null && content.sameAs(base) && known.sent.isEmpty()) {
                memory.inStep(sql, table, id, stored.rev)
                continue
            }
            if (table.name to id in skip || table.links(content.fields).any { it !in included && mustGoFirst(sql, it) }) {
                hold(table, known)
                continue
            }
            // A row that comes back is sent whole: the server may have kept nothing of it.
            val there = base?.takeUnless { it.deleted }?.fields.orEmpty()
            val fields = content.fields.filter { (field, value) -> field !in table.readOnly && !(field in there && FieldValues.same(value, there[field])) }
            items += SyncWriteDto(
                table.name, id, known?.serverRev ?: 0, createdAt = (stored.data["createdAt"] as Number).toLong().takeIf { base == null },
                data = table.write(fields),
            )
            included += table.name to id
            memory.sending(sql, table, id, content)
        }
        for (table in SyncTables.all.reversed()) {
            for (id in rows.ids(sql, table, waiting(table, deleted = true))) {
                if (items.size == limit || table.name to id in skip || table.name to id in held) continue
                val stored = rows.get(sql, table, id)!!
                val known = memory.known(sql, table, id)!!
                if (known.base!!.deleted && known.sent.isEmpty()) {
                    memory.inStep(sql, table, id, stored.rev)
                    continue
                }
                items += SyncWriteDto(table.name, id, known.serverRev, deleted = true)
                memory.sending(sql, table, id, table.content(stored))
            }
        }
        if (items.isEmpty()) null else SyncPushInput(mark, items)
    }

    /**
     * The changed rows that may be sent (as in [PhoneRows.ids]): all without a question, and those the server refused
     * before. Built-in entries nobody touched exist everywhere. A deletion of a row the server never confirmed is not
     * sent; should the row turn up there after all, it becomes a question.
     */
    private fun waiting(table: SyncTable, deleted: Boolean): String {
        val change = if (deleted) "t.deleted = 1 AND s.base IS NOT NULL" else "t.deleted = 0"
        val touched = if ("seedKey" in table.fields) "(t.seedKey IS NULL OR t.updatedAt <> 0)" else "1"
        return "$change AND $touched AND t.rev <> COALESCE(s.localRev, 0) AND (i.rowId IS NULL OR i.kind = '${SyncQuestion.REJECTED.stored}')"
    }

    /**
     * Whether the row behind [link] is live on the phone and has to reach the server before a row that uses it. A
     * built-in entry is never sent: a server that does not know it yet refuses the row, and the person sees why.
     */
    private fun mustGoFirst(sql: Sql, link: Pair<String, String>): Boolean {
        val table = SyncTables.byName(link.first) ?: return false
        val stored = rows.get(sql, table, link.second)?.takeUnless { it.deleted } ?: return false
        val base = memory.known(sql, table, link.second)?.base
        return if (base == null) stored.data["seedKey"] == null || stored.updatedAt != 0L else base.deleted
    }

    /**
     * Takes the server's answer over; returns what it refused, for [finish] or for sending it again in the same run.
     * A row refused only because one it uses was refused is not among them: it waits for that one.
     */
    fun take(answer: SyncPushResultDto): List<SyncResultDto> = db.write { sql ->
        val refused = ArrayList<SyncResultDto>()
        val missing = HashSet<Pair<String, String>>()
        val stillUsed = answer.results.filter { it.status != SyncResultDto.OK }.flatMap { result ->
            SyncTables.byName(result.table)?.let { table -> memory.known(sql, table, result.id)?.base?.let { table.uses(table.content(it).fields) } }.orEmpty()
        }.toSet()
        for (result in answer.results) {
            val table = SyncTables.byName(result.table) ?: continue
            if (result.status == SyncResultDto.OK) {
                result.row?.let { take(sql, it, own = true) }
                continue
            }
            memory.notTaken(sql, table, result.id)
            if (result.status != SyncResultDto.REJECTED) continue
            val key = table.name to result.id
            val phone = table.content(rows.get(sql, table, result.id) ?: continue)
            if (result.code == ErrorCodes.IN_USE) {
                // Unless it is a row of this answer that still uses the entry, because its own change did not go through.
                if (phone.deleted && key !in stillUsed) memory.ask(sql, table, result.id, SyncQuestion.IN_USE)
            } else {
                if (table.links(phone.fields).none { it in missing }) refused += result
                missing += key
            }
        }
        memory.setState(sql, MARK, answer.mark)
        follow(sql)
        refused
    }

    /** Ends a run: the person sees what the server [refused] for good, and a [complete] run is remembered. */
    fun finish(refused: Collection<SyncResultDto>, complete: Boolean) = db.write { sql ->
        for (result in refused) {
            val table = SyncTables.byName(result.table) ?: continue
            val issue = memory.issue(sql, table, result.id)
            if (issue == null || issue.question == SyncQuestion.REJECTED) {
                memory.save(sql, Issue(result.table, result.id, SyncQuestion.REJECTED, emptySet(), result.code, result.message))
            }
        }
        if (complete) memory.setState(sql, LAST_SUCCESS, store.now().toString())
    }

    // ---- Questions -----------------------------------------------------------------------

    /** Everything that waits for the person, oldest first. */
    fun issues(): List<SyncIssue> = db.write { sql ->
        refresh(sql)
        memory.issues(sql).mapNotNull { issue(sql, it) }
    }

    private fun issue(sql: Sql, issue: Issue): SyncIssue? {
        val table = SyncTables.byName(issue.table) ?: return null
        val stored = rows.get(sql, table, issue.id) ?: return null
        val base = memory.known(sql, table, issue.id)?.base
        return SyncIssue(
            table, issue.id, issue.question, issue.fields, issue.code, issue.message, table.content(stored), stored.updatedAt,
            base?.let(table::content), base?.updatedAt, base?.updatedBy,
        )
    }

    /** Carries out what the person decided about a row; an answer that no longer fits its question changes nothing. */
    fun answer(table: String, id: String, answer: SyncAnswer) = db.write { sql ->
        refresh(sql)
        SyncTables.byName(table)?.let { answer(sql, it, id, answer) }
        follow(sql)
    }

    /** Settles every question in favour of [side], as [SyncIssue.answers] says. */
    fun answerAll(side: SyncSide) = db.write { sql ->
        refresh(sql)
        for (open in memory.issues(sql)) {
            val issue = issue(sql, open) ?: continue
            for (answer in issue.answers(side)) answer(sql, issue.table, issue.id, answer)
        }
        follow(sql)
    }

    /** A decision is an edit of this moment, also when the phone's row stays as it is. */
    private fun answer(sql: Sql, table: SyncTable, id: String, answer: SyncAnswer) {
        val issue = memory.issue(sql, table, id) ?: return
        val stored = rows.get(sql, table, id)!!
        val base = memory.known(sql, table, id)?.base
        fun keep(changes: Row = emptyMap()) {
            rows.change(sql, table, stored, changes, deleted = false)
            memory.save(sql, Issue(issue.table, id, null, issue.fields))
        }
        when (answer) {
            SyncAnswer.Keep -> if (issue.question != null && issue.question != SyncQuestion.REJECTED) keep()
            SyncAnswer.Archive -> if (issue.question == SyncQuestion.IN_USE) keep(mapOf("isActive" to false))
            SyncAnswer.Delete -> when (issue.question) {
                SyncQuestion.DELETED_ON_SERVER -> {
                    memory.inStep(sql, table, id, rows.take(sql, table, base!!, table.content(base), stored))
                    memory.close(sql, table.name, id)
                }
                SyncQuestion.DELETED_ON_PHONE -> memory.close(sql, table.name, id)
                else -> Unit
            }
            is SyncAnswer.Fields -> {
                val server = base?.let { table.content(it).fields }.orEmpty()
                val chosen = answer.choices.filterKeys { it in issue.fields }
                val theirs = chosen.filterValues { it == SyncSide.SERVER }.keys.flatMap { table.groups.getValue(it) }.filter { it in server }.associateWith { server[it] }
                val phone = table.content(stored).fields
                val row = GroupMerge.attach(table, phone + theirs, phone, server) { phone }
                if (chosen.isNotEmpty()) rows.change(sql, table, stored, theirs + row.filterKeys { it in table.attachedFields })
                memory.save(sql, Issue(issue.table, id, issue.question, issue.fields - chosen.keys, issue.code, issue.message))
            }
            SyncAnswer.SendAgain -> if (issue.question == SyncQuestion.REJECTED) memory.close(sql, table.name, id)
        }
    }

    /** Brings the questions up to date with what the person did since: editing or deleting a row answers some of them. */
    private fun refresh(sql: Sql) {
        for (issue in memory.issues(sql)) {
            val table = SyncTables.byName(issue.table)
            val stored = table?.let { rows.get(sql, it, issue.id) }
            if (stored == null) {
                memory.close(sql, issue.table, issue.id)
                continue
            }
            val phone = table.content(stored)
            val server = memory.known(sql, table, issue.id)?.base?.let(table::content)
            if (phone.deleted && server?.deleted == true) {
                memory.inStep(sql, table, issue.id, stored.rev)
                memory.close(sql, issue.table, issue.id)
                continue
            }
            // Named after a field, so a question outlives a version of the app that groups the fields differently.
            val open = issue.fields.mapNotNull(table::groupOf).filter { group ->
                server != null && table.groups.getValue(group).any { it in server.fields && !FieldValues.same(phone.fields[it], server.fields[it]) }
            }.toSet()
            val question = when (issue.question) {
                SyncQuestion.DELETED_ON_SERVER -> issue.question.takeIf { server?.deleted == true }
                SyncQuestion.DELETED_ON_PHONE -> issue.question.takeIf { phone.deleted }
                SyncQuestion.IN_USE -> issue.question.takeIf { phone.deleted && (server != null || References.count(sql, table.spec, issue.id) > 0) }
                // Nothing is left to send when the row says what the server has, or the server never had it.
                SyncQuestion.REJECTED -> issue.question.takeUnless { if (server == null) phone.deleted else phone.sameAs(server) }
                null -> null
            } ?: SyncQuestion.DELETED_ON_PHONE.takeIf { phone.deleted && open.isNotEmpty() }
            memory.save(sql, Issue(issue.table, issue.id, question, open, issue.code, issue.message))
        }
        if (isWhole(sql)) repair.dropNotes(sql)
    }

    /** What follows from rows of several tables, once they are all there. */
    private fun follow(sql: Sql) {
        if (!isWhole(sql)) return
        repair.fixLinks(sql)
        WriteContext.within(WriteContext(WriteContext.LOCAL)) { then(sql) }
    }

    /** Not between two pages: what a row links to may still be on its way then. */
    private fun isWhole(sql: Sql) = memory.state(sql, PARTIAL) == null

    // ---- A restored server ---------------------------------------------------------------

    /**
     * The server's data was replaced by a backup (`epoch_changed`), or it is another server, and the person wants to
     * join both: everything is compared again without a common past. What the server lacks is sent, what differs is
     * asked.
     */
    fun startOver() = db.write { sql ->
        memory.forgetServer(sql)
        forgetPosition(sql)
    }

    /**
     * An older state of the phone's data is back, because the person wanted it, on a phone that is on its own. What it says of a
     * server is from back then: a sync that went on from there would undo without a word what they have just brought back. So
     * this phone knows of no server any more. The next one is joined like a new one, and whatever differs in a row that was in step
     * once is asked, also what one side has left empty or deleted. Only how food challenges went is still known (`Challenges`).
     */
    fun forget() = db.write { sql ->
        memory.forget(sql)
        forgetPosition(sql)
    }

    private fun forgetPosition(sql: Sql) {
        for (key in listOf(MARK, CURSOR, PARTIAL, LOADED, LOADING, LAST_SUCCESS)) memory.setState(sql, key, null)
    }

    // ---- Edits in a form that was open meanwhile -----------------------------------------

    override fun merge(sql: Sql, spec: TableSpec, base: Row, current: Stored, incoming: Row): Row {
        val table = SyncTables.byName(spec.name) ?: return incoming
        val now = table.content(current).fields
        val merged = GroupMerge.merge(table, listOf(table.blank + base), now + incoming, now)
        // Asked is only what came from the server without the person having seen it. What they changed on this phone
        // meanwhile, in another form, gives way to the newer edit.
        val open = merged.open.filter { it in unseen(sql, table, base, current) }.toSet()
        if (open.isNotEmpty()) memory.ask(sql, table, current.id, null, open)
        WriteContext.current.conflicts += open
        return merged.fields
    }

    override fun returns(sql: Sql, spec: TableSpec, current: Stored): Boolean {
        val table = SyncTables.byName(spec.name) ?: return false
        if (memory.known(sql, table, current.id)?.base?.deleted != true) return false
        memory.ask(sql, table, current.id, SyncQuestion.DELETED_ON_SERVER)
        return true
    }

    override fun deleting(sql: Sql, spec: TableSpec, base: Row?, current: Stored) {
        val table = SyncTables.byName(spec.name) ?: return
        if (base == null || unseen(sql, table, base, current).isNotEmpty()) memory.ask(sql, table, current.id, SyncQuestion.DELETED_ON_PHONE)
    }

    /** The groups that the server changed since the person opened the row as [base]. */
    private fun unseen(sql: Sql, table: SyncTable, base: Row, current: Stored): Set<String> {
        val server = memory.known(sql, table, current.id)?.base?.let { table.content(it).fields } ?: return emptySet()
        val now = table.content(current).fields
        val seen = table.blank + base
        return table.groups.filter { (group, fields) ->
            if (group in table.sets) {
                val (ids, before, there) = listOf(now, seen, server).map { row -> (row[group] as? List<*>).orEmpty().map { it.toString() }.toSet() }
                (ids + before).any { it in ids != it in before && it in ids == it in there }
            } else {
                fields.any { !FieldValues.same(now[it], seen[it]) } && fields.all { it !in server || FieldValues.same(now[it], server[it]) }
            }
        }.keys
    }

    private companion object {
        const val YES = "1"

        // Keys of `sync_state`.
        const val ACTIVE = "active"
        const val MARK = "mark"
        const val CURSOR = "cursor"

        /** Set between the first and the last page of a load. */
        const val PARTIAL = "partial"

        /** [SyncTables.signature] of the last complete load from the beginning, and of the one under way. */
        const val LOADED = "loaded"
        const val LOADING = "loading"
        const val LAST_SUCCESS = "lastSuccess"
    }
}
