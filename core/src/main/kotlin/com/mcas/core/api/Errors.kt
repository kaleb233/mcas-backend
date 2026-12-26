package com.mcas.core.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ErrorDto(
    val error: String,
    val message: String? = null,
    val details: JsonElement? = null,
)

/**
 * Every value of [ErrorDto.error]. Clients translate them (the web app under `errors.<code>`); a code never changes
 * its meaning, new ones may be added.
 */
object ErrorCodes {
    /** 400: a field failed validation; [ErrorDto.message] names it. */
    const val VALIDATION = "validation"
    /** 400: the body is not the expected JSON. */
    const val BAD_REQUEST = "bad_request"
    /** 400: an update or delete without `baseRev`. */
    const val BASE_REV_REQUIRED = "base_rev_required"
    const val PASSWORD_TOO_SHORT = "password_too_short"
    const val INVALID_BACKUP = "invalid_backup"
    const val INVALID_IMPORT = "invalid_import"
    /** 400: wrong, expired or used pairing code. */
    const val INVALID_CODE = "invalid_code"

    /** 401: not logged in (no or expired session, unknown device token). */
    const val UNAUTHORIZED = "unauthorized"
    /** 401: wrong username or password; 400 when changing the password. */
    const val INVALID_CREDENTIALS = "invalid_credentials"
    /** 401: the device was disconnected in the web app; pair it again. */
    const val DEVICE_REVOKED = "device_revoked"

    /** 403: a write without `X-Requested-With: mcas`. */
    const val CSRF = "csrf"
    /** 403: not allowed with a device token (import, backups, password, device management, file clean-up). */
    const val DEVICE_FORBIDDEN = "device_forbidden"
    /** 403: only a paired device may call this. */
    const val DEVICE_ONLY = "device_only"

    const val NOT_FOUND = "not_found"
    const val FILE_MISSING = "file_missing"
    const val NO_THUMBNAIL = "no_thumbnail"

    /** 409: the row changed since `baseRev` (web app: reload; clients in merge mode get a merge instead). */
    const val STALE = "stale"
    /** 409: a catalogue entry is still used; archive it instead. */
    const val IN_USE = "in_use"
    /** 409: a client id already names a row with different content. */
    const val ID_CONFLICT = "id_conflict"
    /** 409: the row was deleted; deletions are final. */
    const val DELETED = "deleted"
    /** 409: the server's data was replaced by a backup since the phone last synced; the person decides how to go on. */
    const val EPOCH_CHANGED = "epoch_changed"
    const val SCHEDULE_OVERLAP = "schedule_overlap"
    const val CHALLENGE_ACTIVE = "challenge_active"
    /** 409: another trial has some of these days. */
    const val TRIAL_OVERLAP = "trial_overlap"
    /** 409: the trial does not go with the regular medication: something new is taken regularly already, or what is taken otherwise is not. */
    const val TRIAL_PLAN = "trial_plan"
    const val SAFETY_CONFIRMATION_REQUIRED = "safety_confirmation_required"
    const val NO_VERDICT = "no_verdict"
    const val SETUP_DONE = "setup_done"
    const val BACKUP_OLDER = "backup_older"

    const val TOO_LARGE = "too_large"
    const val FILE_TOO_LARGE = "file_too_large"
    const val UNSUPPORTED_FILE_TYPE = "unsupported_file_type"
    const val RATE_LIMITED = "rate_limited"
    const val STORAGE_FULL = "storage_full"
    const val INTERNAL = "internal"

    val all: List<String> = listOf(
        VALIDATION, BAD_REQUEST, BASE_REV_REQUIRED, PASSWORD_TOO_SHORT, INVALID_BACKUP, INVALID_IMPORT, INVALID_CODE,
        UNAUTHORIZED, INVALID_CREDENTIALS, DEVICE_REVOKED, CSRF, DEVICE_FORBIDDEN, DEVICE_ONLY,
        NOT_FOUND, FILE_MISSING, NO_THUMBNAIL, STALE, IN_USE, ID_CONFLICT, DELETED, EPOCH_CHANGED, SCHEDULE_OVERLAP,
        CHALLENGE_ACTIVE, TRIAL_OVERLAP, TRIAL_PLAN, SAFETY_CONFIRMATION_REQUIRED, NO_VERDICT, SETUP_DONE, BACKUP_OLDER, TOO_LARGE, FILE_TOO_LARGE,
        UNSUPPORTED_FILE_TYPE, RATE_LIMITED, STORAGE_FULL, INTERNAL,
    )
}
