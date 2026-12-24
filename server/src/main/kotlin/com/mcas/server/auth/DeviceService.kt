package com.mcas.server.auth

import com.mcas.core.store.Cursor
import com.mcas.core.api.DeviceDto
import com.mcas.core.store.string
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.UserDto
import com.mcas.core.api.ApiException
import com.mcas.core.api.badRequest
import com.mcas.core.api.notFound
import com.mcas.server.db.Database
import com.mcas.server.db.Ids
import com.mcas.core.store.exec
import com.mcas.core.store.longOrNull
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import com.mcas.core.store.toMap
import io.ktor.http.HttpStatusCode
import java.security.SecureRandom
import com.mcas.core.store.Sql
import java.util.concurrent.ConcurrentHashMap
import com.mcas.core.api.Protocol
import com.mcas.core.PairingLink

/**
 * Paired devices (ADR 0017): the web app shows a one-time code as QR code, the app exchanges it for a device token.
 * Codes and tokens are stored only as SHA-256 hashes; a token stays valid until its device is disconnected.
 */
class DeviceService(
    private val db: Database,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val TOKEN_PREFIX = Protocol.TOKEN_PREFIX
        const val CODE_TTL_MS = 10 * 60_000L
        const val CODE_LENGTH = 8
        private const val TOUCH_INTERVAL_MS = 5 * 60_000L

        /** Crockford Base32: no I, L, O or U, so a typed code cannot be misread. */
        private const val CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        /** Upper case without separators; I and L read as 1, O as 0 (Crockford), as the app reads it too. */
        fun normalizeCode(raw: String): String = PairingLink.normalizeCode(raw)

        fun formatCode(code: String) = code.chunked(4).joinToString("-")
    }

    data class Code(val code: String, val expiresAt: Long)

    data class Paired(val deviceId: String, val token: String, val user: UserDto)

    data class DeviceCaller(val user: UserDto, val deviceId: String)

    private val random = SecureRandom()
    private val limiter = LoginRateLimiter(clock)
    private val lastTouch = ConcurrentHashMap<String, Long>()

    /** A new code for [userId]; unused older codes stop working, so only the code on screen pairs. */
    fun createCode(userId: String): Code {
        val code = (1..CODE_LENGTH).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")
        val now = clock()
        db.write { conn ->
            conn.exec("DELETE FROM pairing_codes WHERE usedAt IS NULL OR expiresAt <= ?", now)
            conn.exec(
                "INSERT INTO pairing_codes (codeHash, userId, createdAt, expiresAt) VALUES (?, ?, ?, ?)",
                Ids.sha256Hex(code), userId, now, now + CODE_TTL_MS,
            )
        }
        return Code(code, now + CODE_TTL_MS)
    }

    /** Exchanges a valid code for a device token. Wrong codes count like failed logins of [clientKey]. */
    fun pair(rawCode: String, deviceName: String, platform: String?, appVersion: String?, clientKey: String): Paired {
        limiter.check(clientKey)
        val name = deviceName.trim()
        if (name.isEmpty() || name.length > 64) badRequest(ErrorCodes.VALIDATION, "deviceName must be 1-64 characters")
        if ((platform?.length ?: 0) > 32 || (appVersion?.length ?: 0) > 32) badRequest(ErrorCodes.VALIDATION, "platform or appVersion too long")
        val code = normalizeCode(rawCode)
        val now = clock()
        val paired = if (code.length != CODE_LENGTH || code.any { it !in CODE_ALPHABET }) {
            null
        } else {
            db.write { conn ->
                val codeHash = Ids.sha256Hex(code)
                val userId = conn.queryOne(
                    "SELECT userId FROM pairing_codes WHERE codeHash = ? AND usedAt IS NULL AND expiresAt > ?",
                    codeHash, now,
                ) { it.getString(1) } ?: return@write null
                val user = conn.queryOne("SELECT id, username FROM users WHERE id = ?", userId) {
                    UserDto(it.string(1), it.string(2))
                } ?: return@write null
                val id = Ids.newId()
                val token = TOKEN_PREFIX + Ids.token()
                conn.exec(
                    "INSERT INTO devices (id, userId, name, platform, appVersion, tokenHash, createdAt, lastSeenAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    id, user.id, name, platform?.trim()?.ifEmpty { null }, appVersion?.trim()?.ifEmpty { null }, Ids.sha256Hex(token), now, now,
                )
                conn.exec("UPDATE pairing_codes SET usedAt = ?, deviceId = ? WHERE codeHash = ?", now, id, codeHash)
                Paired(id, token, user)
            }
        }
        if (paired == null) {
            limiter.failure(clientKey)
            throw ApiException(HttpStatusCode.BadRequest.value, ErrorCodes.INVALID_CODE, "the pairing code is wrong, expired or already used")
        }
        limiter.success(clientKey)
        lastTouch[Ids.sha256Hex(paired.token)] = now
        return paired
    }

    /** The device behind [token], or null for an unknown token; a disconnected device answers `device_revoked`. */
    fun authenticate(token: String): DeviceCaller? {
        if (!token.startsWith(TOKEN_PREFIX) || token.length > 200) return null
        val tokenHash = Ids.sha256Hex(token)
        val found = db.read { conn ->
            conn.queryOne(
                "SELECT d.id, d.revokedAt, u.id, u.username FROM devices d JOIN users u ON u.id = d.userId WHERE d.tokenHash = ?",
                tokenHash,
            ) { rs -> Triple(rs.string(1), rs.longOrNull("revokedAt"), UserDto(rs.string(3), rs.string(4))) }
        } ?: return null
        val (deviceId, revokedAt, user) = found
        if (revokedAt != null) throw ApiException(HttpStatusCode.Unauthorized.value, ErrorCodes.DEVICE_REVOKED, "this device was disconnected")
        val now = clock()
        if (now - (lastTouch[tokenHash] ?: 0L) > TOUCH_INTERVAL_MS) {
            lastTouch[tokenHash] = now
            db.write { it.exec("UPDATE devices SET lastSeenAt = ? WHERE id = ?", now, deviceId) }
        }
        return DeviceCaller(user, deviceId)
    }

    /** True while the device is paired (not disconnected); for streams that outlive the request that opened them. */
    fun isActive(deviceId: String): Boolean = db.read { conn ->
        conn.queryOne("SELECT 1 FROM devices WHERE id = ? AND revokedAt IS NULL", deviceId) { true }
    } == true

    fun list(): List<DeviceDto> = db.read { conn ->
        conn.query("SELECT * FROM devices WHERE revokedAt IS NULL ORDER BY createdAt DESC") { it.toDevice() }
    }

    fun get(id: String): DeviceDto = db.read { conn ->
        conn.queryOne("SELECT * FROM devices WHERE id = ? AND revokedAt IS NULL", id) { it.toDevice() }
    } ?: notFound("device $id")

    /** Disconnects a device; its token is refused from the next request on. */
    fun revoke(id: String) {
        val changed = db.write { it.exec("UPDATE devices SET revokedAt = ? WHERE id = ? AND revokedAt IS NULL", clock(), id) }
        if (changed == 0) notFound("device $id")
    }

    /** The device has loaded everything there is. */
    fun synced(id: String) {
        db.write { it.exec("UPDATE devices SET lastSyncAt = ? WHERE id = ?", clock(), id) }
    }

    /** Runs [backup] before a device sends its own data for the first time. If that fails, the device's request fails too. */
    @Synchronized
    fun beforeFirstPush(id: String, backup: () -> Unit) {
        val known = db.read { conn -> conn.queryOne("SELECT 1 FROM devices WHERE id = ? AND firstPushAt IS NOT NULL", id) { true } } == true
        if (known) return
        backup()
        db.write { it.exec("UPDATE devices SET firstPushAt = ? WHERE id = ?", clock(), id) }
    }

    /**
     * The device rows as they are now. A backup restore puts them back afterwards, so a disconnected device does not
     * come back and a newly paired one keeps working.
     */
    fun capture(conn: Sql): List<Map<String, Any?>> = conn.query("SELECT * FROM devices") { it.toMap() }

    fun reinstate(conn: Sql, rows: List<Map<String, Any?>>) {
        conn.exec("DELETE FROM pairing_codes")
        conn.exec("DELETE FROM devices")
        val users = conn.query("SELECT id FROM users") { it.string(1) }.toSet()
        for (row in rows.filter { it["userId"] in users }) {
            val columns = row.keys.toList()
            conn.exec(
                "INSERT INTO devices (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})",
                *columns.map { row[it] }.toTypedArray(),
            )
        }
    }

    private fun Cursor.toDevice() = DeviceDto(
        id = string("id"),
        name = string("name"),
        platform = getString("platform"),
        appVersion = getString("appVersion"),
        createdAt = getLong("createdAt"),
        lastSeenAt = longOrNull("lastSeenAt"),
        lastSyncAt = longOrNull("lastSyncAt"),
    )
}
