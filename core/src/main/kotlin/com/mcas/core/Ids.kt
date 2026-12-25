package com.mcas.core

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/**
 * Ids every client must compute exactly like the server: new rows get random UUIDs, the daily log of a date,
 * built-in catalogue rows and the profile get UUIDv5 ids, so the same row created on two devices is one row.
 */
object Ids {
    /** Namespace of the daily log ids (one row per date). */
    val DAILY_LOG_NAMESPACE: UUID = UUID.fromString("9b3f5c2e-6d4a-4e1b-8f7c-2a5d9e0b1c34")

    /** Namespace of built-in symptoms and lab tests, the profile, exceptions to the standing medication and entered usual meals. */
    val SEED_NAMESPACE: UUID = UUID.fromString("4f6a2c1e-8b3d-4a7f-9e5c-1d2b3c4d5e6f")

    /** The one profile row (ADR 0015). */
    val PROFILE_ID: String = uuidV5(SEED_NAMESPACE, "profile:singleton").toString()

    private val UUID_PATTERN = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    fun newId(): String = UUID.randomUUID().toString()

    fun dailyLogId(date: String): String = uuidV5(DAILY_LOG_NAMESPACE, date).toString()

    fun symptomId(seedKey: String): String = uuidV5(SEED_NAMESPACE, "symptom:$seedKey").toString()

    fun labTestId(seedKey: String): String = uuidV5(SEED_NAMESPACE, "labtest:$seedKey").toString()

    /** What was different about one planned intake (ADR 0023); [time] as `HH:mm`. */
    fun intakeId(medicationDefId: String, date: String, time: String): String =
        uuidV5(SEED_NAMESPACE, "intake:$medicationDefId:$date:$time").toString()

    /** The entry that a usual meal becomes on [date] (ADR 0024), the same one whether phone or web makes it. */
    fun usualMealEntryId(usualMealId: String, date: String): String = uuidV5(SEED_NAMESPACE, "usual:$usualMealId:$date").toString()

    /** Whether [id] is one of those above and not drawn at random: then two sides may have made the row on their own. */
    fun isComputed(id: String): Boolean = isValid(id) && id[14] == '5'

    /** Canonical lowercase UUID text, the only form clients may send as a row id. */
    fun isValid(id: String): Boolean = UUID_PATTERN.matches(id)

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
}
