package com.mcas.core.api

/**
 * The HTTP conventions of the API besides paths and bodies (ADR 0016–0018). Server and clients take them from here,
 * so a client never hard-codes a header name.
 */
object Protocol {
    /** Required on every writing `/api` call, also from devices; forged cross-site form posts lack it. */
    const val CSRF_HEADER = "X-Requested-With"
    const val CSRF_VALUE = "mcas"

    /** Device tokens (`Authorization: Bearer mcas_…`); other bearer values are not ours and are ignored. */
    const val TOKEN_PREFIX = "mcas_"

    /** `X-Mcas-Merge: fields` – a stale `baseRev` is merged field by field instead of failing with 409. */
    const val MERGE_HEADER = "X-Mcas-Merge"
    const val MERGE_FIELDS = "fields"

    /** When the change was made, on the client's clock (epoch ms); decides which of two edits is newer. */
    const val EDITED_AT_HEADER = "X-Mcas-Edited-At"

    /** The client's clock when it sent the request, so the server can correct a wrong phone clock. */
    const val CLIENT_TIME_HEADER = "X-Mcas-Client-Time"

    /** Response: fields changed on both sides (the newer edit won), comma separated. */
    const val CONFLICTS_HEADER = "X-Mcas-Conflicts"

    /** In [CONFLICTS_HEADER] when a delete won over changes made since the client's `baseRev`. */
    const val DELETED_AFTER_CHANGE = "deleted-after-change"

    /** Events of the stream `GET /api/events`. */
    object Events {
        /** Connected; data [ReadyEventDto] with the newest rev. */
        const val READY = "ready"

        /** Something was written; data [ChangeEventDto]. */
        const val CHANGE = "change"

        /** A backup was restored: reload everything. */
        const val RESET = "reset"

        /** Keep-alive while nothing happens. */
        const val PING = "ping"
    }

    /** Fields of `PATCH /api/daily-logs/{date}` (check-in). Each is set on its own; JSON null clears it. */
    object DailyLogFields {
        const val WEIGHT_MORNING_KG = "weightMorningKg"
        const val WEIGHT_EVENING_KG = "weightEveningKg"
        const val ENERGY_LEVEL = "energyLevel"
        const val SLEEP_START_TIME = "sleepStartTime"
        const val FIRST_DRINK_TIME = "firstDrinkTime"
        const val URIN_VOLUME_ML = "urinVolumeMl"
        const val URIN_SG = "urinSG"
        const val COMMENT = "comment"
        const val SYMPTOM_FREE = "symptomFree"

        /** The evening answer, each -1, 0 or 1 against a usual day; the night is the one before the day. */
        const val THIRST = "thirst"
        const val NIGHT_RATING = "nightRating"
        const val COMPLAINTS = "complaints"

        val ALL: Set<String> = setOf(
            WEIGHT_MORNING_KG, WEIGHT_EVENING_KG, ENERGY_LEVEL, SLEEP_START_TIME, FIRST_DRINK_TIME, URIN_VOLUME_ML, URIN_SG,
            COMMENT, SYMPTOM_FREE, THIRST, NIGHT_RATING, COMPLAINTS,
        )
    }
}
