package com.mcas.core.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * One row as phones with their own database receive it (ADR 0022). [data] holds the fields of the row's input DTO
 * (`DrinkInput` for `drink_entries`, …) by the same names, plus `date` for a daily log and `seedKey` for a built-in
 * symptom.
 */
@Serializable
data class SyncRowDto(
    /** The row's kind, named as in the live event `change`: `drink_entries`, `food_items`, … */
    val table: String,
    val id: String,
    /** Send it back as `baseRev` when changing the row. */
    val rev: Long,
    val deleted: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    /** Who wrote it last: `web`, `device:<id>`, `import` or `seed`. */
    val updatedBy: String?,
    /** Who created it. */
    val origin: String?,
    val data: JsonObject,
)

/** A page of rows in the order they were written. Rows they point to come along, even when those were written later. */
@Serializable
data class SyncPageDto(
    /**
     * Identifies the server's data as of now. The phone sends the last one it got with every request: if the data was
     * replaced since (a restored backup), revs and cursor mean nothing any more and the server answers `epoch_changed`.
     */
    val mark: String,
    /** The `since` of the next request. */
    val cursor: Long,
    /** There are more rows right now. */
    val more: Boolean,
    /** How many rows follow after this page. */
    val remaining: Int,
    /** The calling device as `updatedBy` names it, so it recognises its own changes. */
    val source: String,
    val rows: List<SyncRowDto>,
    /** All food challenges there are, in every answer that covers a change to one of them; otherwise left out. */
    val challenges: List<SyncChallengeDto>? = null,
    /** The server's time zone. Both sides have to draw the same conclusions from the same entries, wherever the phone is. */
    val timeZone: String? = null,
)

/**
 * A food challenge as far as a phone has to know of it, although only the web app shows and changes it: something severe that
 * came of a step speaks against a trial with that food (ADR 0025).
 */
@Serializable
data class SyncChallengeDto(val id: String, val foodItemId: String, val startDate: String, val status: String, val steps: List<SyncChallengeStepDto>)

/** What was eaten [dayOffset] days after the first one, at [time] or with the meal [mealEntryId], and how that went ([ChallengeStepDto.outcome]). */
@Serializable
data class SyncChallengeStepDto(val dayOffset: Int = 0, val time: Long? = null, val mealEntryId: String? = null, val outcome: String? = null)

/** Changes made on a phone, at most 200; entries a change points to come before it. */
@Serializable
data class SyncPushInput(
    /** From the last answer. */
    val mark: String,
    val items: List<SyncWriteDto>,
)

@Serializable
data class SyncWriteDto(
    val table: String,
    val id: String,
    /** The rev of the row this change is based on, 0 for a row the server does not have. */
    val baseRev: Long,
    val deleted: Boolean = false,
    /** When the phone created a new row (epoch ms). */
    val createdAt: Long? = null,
    /** The changed fields, all of them for a new row. A missing field keeps its value. */
    val data: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class SyncPushResultDto(
    val mark: String,
    /** One result per item, in the same order. */
    val results: List<SyncResultDto>,
)

@Serializable
data class SyncResultDto(
    val table: String,
    val id: String,
    /**
     * `ok`: taken, [row] is the row as stored. `stale`: the row was changed since `baseRev`, load the changes first.
     * `rejected`: refused with [code] and [message], sending it again unchanged does not help.
     */
    val status: String,
    val code: String? = null,
    val message: String? = null,
    val row: SyncRowDto? = null,
) {
    companion object {
        const val OK = "ok"
        const val STALE = "stale"
        const val REJECTED = "rejected"
    }
}
