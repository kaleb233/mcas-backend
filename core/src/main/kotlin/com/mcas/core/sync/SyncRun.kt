package com.mcas.core.sync

import com.mcas.core.api.SyncPageDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.SyncPushResultDto
import com.mcas.core.api.SyncResultDto

/**
 * One complete sync: loads what is new, sends what waits, and repeats until nothing is left. [changes] asks the server
 * for the page at a position, [push] sends changes; both may suspend and may fail at any point, the next run picks up
 * from there. A refusal with `epoch_changed` is for the caller: the person decides between the server's data and
 * [PhoneSync.startOver]. [loaded] hears how many rows are still to come.
 *
 * Returns true when everything is loaded and sent; false when it got nowhere, because other devices kept changing the
 * same rows for example; the next run goes on then.
 */
inline fun PhoneSync.run(
    changes: (PhoneSync.Position) -> SyncPageDto,
    push: (SyncPushInput) -> SyncPushResultDto,
    loaded: (remaining: Int) -> Unit = {},
): Boolean {
    val refused = LinkedHashMap<Pair<String, String>, SyncResultDto>()
    /** Something went through after a change was refused. */
    var room = false
    var idle = 0
    while (idle < SYNC_IDLE_ROUNDS) {
        var news = false
        do {
            val page = changes(begin())
            if (take(page)) news = true
            loaded(page.remaining)
        } while (page.more)
        var input = if (news) null else batch(refused.keys.toSet())
        // What was refused may fit now: an entry it uses came back, or the phase whose days it takes has moved.
        if (input == null && (news || room)) {
            refused.clear()
            room = false
            input = batch()
        }
        if (input == null) {
            finish(refused.values, complete = true)
            return true
        }
        val answer = push(input)
        var blocked = refused.isNotEmpty()
        for (result in answer.results) when (result.status) {
            SyncResultDto.REJECTED -> blocked = true
            SyncResultDto.OK -> if (blocked) room = true
        }
        for (result in take(answer)) refused[result.table to result.id] = result
        val moved = answer.results.zip(input.items).any { (result, item) ->
            result.status == SyncResultDto.REJECTED || result.status == SyncResultDto.OK && result.row?.rev != item.baseRev
        }
        idle = if (news || moved) 0 else idle + 1
    }
    finish(refused.values, complete = false)
    return false
}

/** Rounds in a row in which every change was stale or left the server's row as it was, and yet nothing new came. */
@PublishedApi
internal const val SYNC_IDLE_ROUNDS = 3
