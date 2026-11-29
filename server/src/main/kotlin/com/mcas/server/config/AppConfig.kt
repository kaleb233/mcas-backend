package com.mcas.server.config

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalTime
import java.time.ZoneId

data class AppConfig(
    val host: String,
    val port: Int,
    val dataDir: Path,
    val webDir: Path?,
    val zone: ZoneId,
    val version: String,
    val baseUrl: String?,
    val trustProxy: Boolean,
    /** null = derive from the request scheme (honours X-Forwarded-Proto when [trustProxy] is set). */
    val secureCookies: Boolean?,
    val backupTime: LocalTime,
    val autoBackups: Boolean,
    val maxUploadBytes: Long,
    /** Limit for one photo or document (imports and restores use [maxUploadBytes]). */
    val maxFileBytes: Long = 25L * 1024 * 1024,
) {
    val dbFile: Path get() = dataDir.resolve("mcas.db")
    val backupDir: Path get() = dataDir.resolve("backups")
    val tmpDir: Path get() = dataDir.resolve("tmp")
    val filesDir: Path get() = dataDir.resolve("files")
    /** Derived data (thumbnails); safe to delete, never backed up or exported. */
    val cacheDir: Path get() = dataDir.resolve("cache")

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): AppConfig {
            fun value(key: String): String? = env[key]?.trim()?.takeIf { it.isNotEmpty() }

            val zone = (value("MCAS_TZ") ?: value("TZ"))
                ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                ?: ZoneId.systemDefault()
            val webDir = value("MCAS_WEB_DIR")?.let(Path::of)
                ?: listOf(Path.of("/app/web"), Path.of("web/dist"), Path.of("../web/dist"))
                    .firstOrNull { Files.isRegularFile(it.resolve("index.html")) }

            return AppConfig(
                host = value("MCAS_HOST") ?: "0.0.0.0",
                port = value("MCAS_PORT")?.toIntOrNull() ?: 8420,
                dataDir = Path.of(value("MCAS_DATA_DIR") ?: "./data").toAbsolutePath().normalize(),
                webDir = webDir?.toAbsolutePath()?.normalize(),
                zone = zone,
                version = value("MCAS_VERSION") ?: "dev",
                baseUrl = value("MCAS_BASE_URL")?.trimEnd('/'),
                trustProxy = value("MCAS_TRUST_PROXY").toBool(false),
                secureCookies = value("MCAS_SECURE_COOKIES")?.let { it.toBool(false) },
                backupTime = value("MCAS_BACKUP_TIME")
                    ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                    ?: LocalTime.of(3, 30),
                autoBackups = value("MCAS_AUTO_BACKUPS").toBool(true),
                maxUploadBytes = (value("MCAS_MAX_UPLOAD_MB")?.toLongOrNull() ?: 512L) * 1024 * 1024,
                maxFileBytes = (value("MCAS_MAX_FILE_MB")?.toLongOrNull()?.takeIf { it > 0 } ?: 25L) * 1024 * 1024,
            )
        }

        private fun String?.toBool(default: Boolean): Boolean = when (this?.lowercase()) {
            null -> default
            "1", "true", "yes", "on" -> true
            "0", "false", "no", "off" -> false
            else -> default
        }
    }
}
