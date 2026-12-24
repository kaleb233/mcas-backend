package com.mcas.core.api

import kotlinx.serialization.Serializable

/** A one-time pairing code with everything the app needs to connect, shown as QR code in the web app. */
@Serializable
data class PairingCodeDto(
    /** Eight characters, shown as `ABCD-EFGH`; dashes and case do not matter when typed. */
    val code: String,
    val expiresAt: Long,
    /** Server address for the app: MCAS_BASE_URL if set, otherwise the address the browser used. */
    val url: String,
    /** Content of the QR code: `mcas://pair?v=1&url=…&code=…`. */
    val link: String,
    val qr: QrCodeDto,
)

/** QR code modules: [size] rows of [size] characters, `1` dark and `0` light, without quiet zone. */
@Serializable
data class QrCodeDto(val size: Int, val modules: List<String>)

@Serializable
data class PairInput(
    val code: String,
    /** Shown in the device list, e.g. the phone model. */
    val deviceName: String,
    val platform: String? = null,
    val appVersion: String? = null,
)

/** The token is shown only this once; the server keeps a hash. */
@Serializable
data class PairResultDto(
    val deviceId: String,
    val token: String,
    val user: UserDto,
    val info: InfoDto,
)

@Serializable
data class DeviceDto(
    val id: String,
    val name: String,
    val platform: String?,
    val appVersion: String?,
    val createdAt: Long,
    /** Last request with the device's token (updated at most every 5 minutes). */
    val lastSeenAt: Long?,
    /** When the device last had everything the server has, for a phone that keeps its own database; null if it never synced. */
    val lastSyncAt: Long? = null,
)

/** First event of `GET /api/events`: the newest rev when the stream started. */
@Serializable
data class ReadyEventDto(val rev: Long)

/** Event `change`: rows of these tables were written (bundled over a moment); `sources` are `web` or `device:<id>`. */
@Serializable
data class ChangeEventDto(val rev: Long, val tables: List<String>, val sources: List<String>)
