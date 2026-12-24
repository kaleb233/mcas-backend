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
 * Returns true when everything is loaded and sent; false when other devices kept changing the same rows, the next run
 * goes on then.
 */
inline fun PhoneSync.run(
    changes: (PhoneSync.Position) -> SyncPageDto,
    push: (SyncPushInput) -> SyncPushResultDto,
    loaded: (remaining: Int) -> Unit = {},
): Boolean {
    val refused = LinkedHashMap<Pair<String, String>, SyncResultDto>()
    var idle = 0
    while (idle < SYNC_IDLE_ROUNDS) {
        var news = false
        do {
            val page = changes(begin())
            if (take(page)) news = true
            loaded(page.remaining)
        } while (page.more)
        // What was refused may fit now, because an entry it uses came back for example.
        if (news) refused.clear()
        val batch = batch(refused.keys.toSet())
        if (batch == null) {
            finish(refused.values, complete = true)
            return true
        }
        val answer = push(batch)
        for (result in take(answer)) refused[result.table to result.id] = result
        idle = if (news || answer.results.any { it.status != SyncResultDto.STALE }) 0 else idle + 1
    }
    finish(refused.values, complete = false)
    return false
}

/** Rounds in a row in which every change was stale and yet nothing new came. */
@PublishedApi
internal const val SYNC_IDLE_ROUNDS = 3
