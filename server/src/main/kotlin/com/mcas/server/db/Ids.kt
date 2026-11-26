package com.mcas.server.db

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import java.util.UUID

object Ids {
    private val random = SecureRandom()

    /**
     * Namespace for deterministic DailyLog ids. The Android app must use the same value,
     * so a day created on the phone and on the web gets the same id (one row per date).
     */
    val DAILY_LOG_NAMESPACE: UUID = UUID.fromString("9b3f5c2e-6d4a-4e1b-8f7c-2a5d9e0b1c34")

    fun newId(): String = UUID.randomUUID().toString()

    fun dailyLogId(date: String): String = uuidV5(DAILY_LOG_NAMESPACE, date).toString()

    fun uuidV5(namespace: UUID, name: String): UUID {
        val sha1 = MessageDigest.getInstance("SHA-1")
        sha1.update(ByteBuffer.allocate(16).putLong(namespace.mostSignificantBits).putLong(namespace.leastSignificantBits).array())
        sha1.update(name.toByteArray(Charsets.UTF_8))
        val hash = sha1.digest()
        hash[6] = ((hash[6].toInt() and 0x0f) or 0x50).toByte()
        hash[8] = ((hash[8].toInt() and 0x3f) or 0x80).toByte()
        val buffer = ByteBuffer.wrap(hash, 0, 16)
        return UUID(buffer.long, buffer.long)
    }

    fun token(bytes: Int = 32): String {
        val raw = ByteArray(bytes).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    fun sha256Hex(value: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))
}
