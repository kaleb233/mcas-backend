package com.mcas.server.db

import com.mcas.core.Ids as CoreIds
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import java.util.UUID

/** Server-side ids: the shared ones come from `core`, session and device tokens are only made here. */
object Ids {
    private val random = SecureRandom()

    val DAILY_LOG_NAMESPACE: UUID = CoreIds.DAILY_LOG_NAMESPACE

    fun newId(): String = CoreIds.newId()

    fun dailyLogId(date: String): String = CoreIds.dailyLogId(date)

    fun uuidV5(namespace: UUID, name: String): UUID = CoreIds.uuidV5(namespace, name)

    fun token(bytes: Int = 32): String {
        val raw = ByteArray(bytes).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    fun sha256Hex(value: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))
}
