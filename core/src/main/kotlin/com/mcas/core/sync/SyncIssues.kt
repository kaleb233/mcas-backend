package com.mcas.core.sync

/** What the person has to decide about a row as a whole. */
enum class SyncQuestion(internal val stored: String) {
    /** Deleted on the server, changed on the phone: delete or keep it. */
    DELETED_ON_SERVER("deleted_on_server"),

    /** Deleted on the phone, changed on the server: delete or keep it. */
    DELETED_ON_PHONE("deleted_on_phone"),

    /** Deleted on the phone but still used: archive or keep it. */
    IN_USE("in_use"),

    /** Refused by the server: change it, or send it again. */
    REJECTED("rejected"),
    ;

    internal companion object {
        fun of(stored: String?): SyncQuestion? = entries.firstOrNull { it.stored == stored }
    }
}

/** Whose value stays. */
enum class SyncSide { PHONE, SERVER }

/** The person's decision about a [SyncIssue]. */
sealed interface SyncAnswer {
    /** [SyncQuestion.DELETED_ON_SERVER], [SyncQuestion.DELETED_ON_PHONE], [SyncQuestion.IN_USE]: the entry stays, on both sides. */
    data object Keep : SyncAnswer

    /** [SyncQuestion.DELETED_ON_SERVER], [SyncQuestion.DELETED_ON_PHONE]: it is deleted on both sides. */
    data object Delete : SyncAnswer

    /** [SyncQuestion.IN_USE]: it stays with the rows that use it, but is no longer offered. */
    data object Archive : SyncAnswer

    /** For each group of [SyncIssue.fields] the value that stays; groups left out stay open. */
    data class Fields(val choices: Map<String, SyncSide>) : SyncAnswer

    /** [SyncQuestion.REJECTED]: send it again as it is. */
    data object SendAgain : SyncAnswer
}

/**
 * A row the phone keeps to itself until the person decides (ADR 0022).
 *
 * @property question what happened to the row as a whole; null when only [fields] are open
 * @property fields the groups ([SyncTable.groups]) both sides changed differently
 * @property code why the server refused the row (with [message]), only for [SyncQuestion.REJECTED]
 * @property phone the row on the phone
 * @property server the row on the server as last seen, null if it never had it
 * @property serverUpdatedBy who changed the server's row last: `web`, `device:<id>`, `import`
 */
class SyncIssue(
    val table: SyncTable,
    val id: String,
    val question: SyncQuestion?,
    val fields: Set<String>,
    val code: String?,
    val message: String?,
    val phone: SyncContent,
    val phoneUpdatedAt: Long,
    val server: SyncContent?,
    val serverUpdatedAt: Long?,
    val serverUpdatedBy: String?,
) {
    /**
     * The answers that settle this in favour of [side], for deciding many at once. Empty for a refused row, which only
     * the person can put right. An entry still in use cannot be deleted, so for the phone's side it is archived.
     */
    fun answers(side: SyncSide): List<SyncAnswer> {
        val phone = side == SyncSide.PHONE
        val row = when (question) {
            SyncQuestion.DELETED_ON_SERVER -> if (phone) SyncAnswer.Keep else SyncAnswer.Delete
            SyncQuestion.DELETED_ON_PHONE -> if (phone) SyncAnswer.Delete else SyncAnswer.Keep
            SyncQuestion.IN_USE -> if (phone) SyncAnswer.Archive else SyncAnswer.Keep
            SyncQuestion.REJECTED -> return emptyList()
            null -> null
        }
        return listOfNotNull(row, SyncAnswer.Fields(fields.associateWith { side }).takeIf { fields.isNotEmpty() })
    }
}
