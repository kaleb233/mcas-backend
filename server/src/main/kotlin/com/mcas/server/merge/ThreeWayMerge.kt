package com.mcas.server.merge

import com.mcas.server.db.Row
import com.mcas.server.db.Values

/**
 * Field-wise three-way merge of a row changed on two sides since a common base.
 *
 * - only incoming changed a field  -> incoming value
 * - only the server changed it     -> server value
 * - both changed it differently    -> newer updatedAt wins, reported as conflict
 *
 * A missing base means "all fields null" (first contact), and fields absent from [incoming]
 * count as unchanged, so columns the other side does not know about are never reset.
 */
object ThreeWayMerge {
    private val bookkeeping = setOf("id", "createdAt", "updatedAt")

    data class Result(
        val merged: Row,
        val changed: Boolean,
        val conflicts: List<String>,
    )

    fun merge(
        base: Row?,
        server: Row,
        incoming: Row,
        incomingUpdatedAt: Long,
        serverUpdatedAt: Long,
    ): Result {
        val merged = LinkedHashMap(server)
        val conflicts = mutableListOf<String>()
        var changed = false
        for ((field, incomingValue) in incoming) {
            if (field in bookkeeping) continue
            val serverValue = server[field]
            if (Values.same(serverValue, incomingValue)) continue
            val baseValue = base?.get(field)
            val incomingChanged = !Values.same(incomingValue, baseValue)
            val serverChanged = !Values.same(serverValue, baseValue)
            val takeIncoming = when {
                incomingChanged && !serverChanged -> true
                !incomingChanged && serverChanged -> false
                else -> {
                    conflicts += field
                    incomingUpdatedAt > serverUpdatedAt
                }
            }
            if (takeIncoming) {
                merged[field] = incomingValue
                changed = true
            }
        }
        if (changed) merged["updatedAt"] = maxOf(incomingUpdatedAt, serverUpdatedAt)
        return Result(merged, changed, conflicts)
    }

    /** Set merge for meal food ids: apply incoming additions/removals relative to base. */
    fun mergeSets(base: Collection<String>?, server: Collection<String>, incoming: Collection<String>): List<String> {
        val baseSet = base?.toSet().orEmpty()
        val added = incoming.toSet() - baseSet
        val removed = baseSet - incoming.toSet()
        return ((server.toSet() - removed) + added).sorted()
    }

    /** True if [current] differs from [base] in any field that [base] knows about. */
    fun changedSince(base: Row, current: Row, fields: Collection<String> = base.keys): Boolean =
        fields.filter { it !in bookkeeping }.any { field -> !Values.same(base[field], current[field]) }
}
