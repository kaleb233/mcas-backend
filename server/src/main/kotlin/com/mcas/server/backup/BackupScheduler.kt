package com.mcas.server.backup

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Daily backup at a fixed local time; catches up once after start if the last one is older than a day. */
class BackupScheduler(
    private val backups: BackupService,
    private val time: LocalTime,
    private val zone: ZoneId,
) {
    private val log = LoggerFactory.getLogger(BackupScheduler::class.java)

    fun start(scope: CoroutineScope): Job = scope.launch(Dispatchers.IO) {
        delay(Duration.ofMinutes(1).toMillis())
        val lastAuto = backups.list().filter { it.kind == "auto" }.maxOfOrNull { it.createdAt } ?: 0L
        if (System.currentTimeMillis() - lastAuto > Duration.ofHours(26).toMillis()) runBackup()
        while (isActive) {
            delay(millisUntilNext())
            runBackup()
        }
    }

    private fun runBackup() {
        runCatching {
            backups.create("auto")
            backups.applyRetention()
        }.onFailure { log.error("Scheduled backup failed", it) }
    }

    private fun millisUntilNext(): Long {
        val now = ZonedDateTime.now(zone)
        var next = now.with(time).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next).toMillis().coerceAtLeast(1_000)
    }
}
