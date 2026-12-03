package com.mcas.server.auth

import com.mcas.core.api.ApiException
import com.mcas.core.store.string
import com.mcas.core.api.UserDto
import com.mcas.core.api.badRequest
import com.mcas.server.db.Database
import com.mcas.server.db.Ids
import com.mcas.core.store.exec
import com.mcas.core.store.queryOne
import com.password4j.Argon2Function
import com.password4j.Password
import com.password4j.types.Argon2
import io.ktor.http.HttpStatusCode
import java.util.concurrent.ConcurrentHashMap

class AuthService(
    private val db: Database,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val COOKIE = "mcas_session"
        const val SESSION_TTL_MS = 30L * 24 * 60 * 60 * 1000
        const val MIN_PASSWORD_LENGTH = 8
        private const val TOUCH_INTERVAL_MS = 5L * 60 * 1000
    }

    data class Session(val user: UserDto, val token: String, val expiresAt: Long)

    // OWASP recommendation for Argon2id: 19 MiB memory, 2 iterations, parallelism 1.
    private val argon2 = Argon2Function.getInstance(19_456, 2, 1, 32, Argon2.ID, 19)
    private val dummyHash: String by lazy { hash("timing-equaliser-password") }
    private val limiter = LoginRateLimiter(clock)
    private val lastTouch = ConcurrentHashMap<String, Long>()

    fun hash(password: String): String = Password.hash(password).addRandomSalt(16).with(argon2).result

    fun verify(password: String, hash: String): Boolean =
        runCatching { Password.check(password, hash).with(Argon2Function.getInstanceFromHash(hash)) }.getOrDefault(false)

    fun needsSetup(): Boolean = db.read { conn ->
        (conn.queryOne("SELECT COUNT(*) FROM users") { it.getLong(1) } ?: 0L) == 0L
    }

    fun setup(username: String, password: String, userAgent: String?): Session {
        val name = validateUsername(username)
        validatePassword(password)
        val hashed = hash(password)
        val user = db.write { conn ->
            val count = conn.queryOne("SELECT COUNT(*) FROM users") { it.getLong(1) } ?: 0L
            if (count > 0) throw ApiException(HttpStatusCode.Conflict.value, "setup_done")
            val id = Ids.newId()
            conn.exec("INSERT INTO users (id, username, passwordHash, createdAt) VALUES (?, ?, ?, ?)", id, name, hashed, clock())
            UserDto(id, name)
        }
        return createSession(user, userAgent)
    }

    fun login(username: String, password: String, clientKey: String, userAgent: String?): Session {
        limiter.check(clientKey)
        val row = db.read { conn ->
            conn.queryOne("SELECT id, username, passwordHash FROM users WHERE username = ?", username.trim()) {
                Triple(it.string(1), it.string(2), it.string(3))
            }
        }
        val ok = if (row == null) {
            verify(password, dummyHash)
            false
        } else {
            verify(password, row.third)
        }
        if (!ok || row == null) {
            limiter.failure(clientKey)
            throw ApiException(HttpStatusCode.Unauthorized.value, "invalid_credentials")
        }
        limiter.success(clientKey)
        return createSession(UserDto(row.first, row.second), userAgent)
    }

    fun authenticate(token: String?): UserDto? {
        if (token.isNullOrBlank() || token.length > 200) return null
        val tokenHash = Ids.sha256Hex(token)
        val now = clock()
        val user = db.read { conn ->
            conn.queryOne(
                """
                SELECT u.id, u.username FROM sessions s JOIN users u ON u.id = s.userId
                WHERE s.tokenHash = ? AND s.expiresAt > ?
                """.trimIndent(),
                tokenHash, now,
            ) { UserDto(it.string(1), it.string(2)) }
        } ?: return null
        val last = lastTouch[tokenHash] ?: 0L
        if (now - last > TOUCH_INTERVAL_MS) {
            lastTouch[tokenHash] = now
            db.write { conn ->
                conn.exec(
                    "UPDATE sessions SET lastSeenAt = ?, expiresAt = ? WHERE tokenHash = ?",
                    now, now + SESSION_TTL_MS, tokenHash,
                )
            }
        }
        return user
    }

    /** True while the session behind [token] exists and has not expired; unlike [authenticate] it does not extend it. */
    fun isActive(token: String?): Boolean {
        if (token.isNullOrBlank() || token.length > 200) return false
        return db.read { conn ->
            conn.queryOne("SELECT 1 FROM sessions WHERE tokenHash = ? AND expiresAt > ?", Ids.sha256Hex(token), clock()) { true }
        } == true
    }

    fun logout(token: String?) {
        if (token.isNullOrBlank()) return
        val tokenHash = Ids.sha256Hex(token)
        lastTouch.remove(tokenHash)
        db.write { it.exec("DELETE FROM sessions WHERE tokenHash = ?", tokenHash) }
    }

    fun changePassword(userId: String, currentPassword: String, newPassword: String, keepToken: String?) {
        validatePassword(newPassword)
        val stored = db.read { conn ->
            conn.queryOne("SELECT passwordHash FROM users WHERE id = ?", userId) { it.getString(1) }
        } ?: throw ApiException(HttpStatusCode.Unauthorized.value, "unauthorized")
        if (!verify(currentPassword, stored)) throw ApiException(HttpStatusCode.BadRequest.value, "invalid_credentials")
        val hashed = hash(newPassword)
        val keepHash = keepToken?.let(Ids::sha256Hex)
        db.write { conn ->
            conn.exec("UPDATE users SET passwordHash = ? WHERE id = ?", hashed, userId)
            conn.exec("DELETE FROM sessions WHERE userId = ? AND tokenHash IS NOT ?", userId, keepHash)
        }
    }

    private fun createSession(user: UserDto, userAgent: String?): Session {
        val token = Ids.token()
        val now = clock()
        val expiresAt = now + SESSION_TTL_MS
        db.write { conn ->
            conn.exec("DELETE FROM sessions WHERE expiresAt <= ?", now)
            conn.exec(
                "INSERT INTO sessions (tokenHash, userId, createdAt, lastSeenAt, expiresAt, userAgent) VALUES (?, ?, ?, ?, ?, ?)",
                Ids.sha256Hex(token), user.id, now, now, expiresAt, userAgent?.take(300),
            )
        }
        return Session(user, token, expiresAt)
    }

    private fun validateUsername(username: String): String {
        val name = username.trim()
        if (name.isEmpty() || name.length > 64) badRequest("validation", "username must be 1-64 characters")
        return name
    }

    private fun validatePassword(password: String) {
        if (password.length < MIN_PASSWORD_LENGTH) badRequest("password_too_short", "password needs at least $MIN_PASSWORD_LENGTH characters")
        if (password.length > 256) badRequest("validation", "password is too long")
    }
}

/** Slows down password guessing: at most 10 failed logins per client within 15 minutes. */
class LoginRateLimiter(private val clock: () -> Long) {
    private val window = 15L * 60 * 1000
    private val maxFailures = 10
    private val failures = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun check(key: String) {
        val queue = failures[key] ?: return
        synchronized(queue) {
            prune(queue)
            if (queue.size >= maxFailures) throw ApiException(HttpStatusCode.TooManyRequests.value, "rate_limited")
        }
    }

    fun failure(key: String) {
        val queue = failures.getOrPut(key) { ArrayDeque() }
        synchronized(queue) {
            prune(queue)
            queue.addLast(clock())
        }
    }

    fun success(key: String) {
        failures.remove(key)
    }

    private fun prune(queue: ArrayDeque<Long>) {
        val cutoff = clock() - window
        while (queue.isNotEmpty() && queue.first() < cutoff) queue.removeFirst()
    }
}
