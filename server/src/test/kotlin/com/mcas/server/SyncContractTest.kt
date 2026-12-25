package com.mcas.server

import com.mcas.core.contract.SyncContract
import com.mcas.server.db.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals

/** Core's sync (ADR 0022), both halves of it, on the server's SQLite. The phone runs the same on its own. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SyncContractTest {
    private val dir = Files.createTempDirectory("mcas-sync-")
    private val databases by lazy { List(SyncContract.DATABASES) { Database(dir.resolve("$it.db")).apply { start() } } }

    @AfterAll
    fun close() {
        databases.forEach { it.close() }
        dir.toFile().deleteRecursively()
    }

    @TestFactory
    fun `the sync keeps its promises`(): List<DynamicTest> =
        SyncContract.cases.map { case -> DynamicTest.dynamicTest(case.name) { case.check(databases) } }

    /**
     * Random histories: everything that can happen, in any order. `SYNC_RUNS` plays more than the usual number of each
     * kind, `SYNC_SEED` starts elsewhere; a failure names its seed.
     */
    @Test
    fun `random histories end in step and lose nothing`() {
        val runs = System.getenv("SYNC_RUNS")?.toIntOrNull() ?: 60
        val seed = System.getenv("SYNC_SEED")?.toLongOrNull() ?: 1L
        val threads = Runtime.getRuntime().availableProcessors()
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val parts = SyncContract.histories.flatMap { history ->
                (0 until threads).map { part ->
                    pool.submit(
                        Callable {
                            val memory = List(SyncContract.DATABASES) { MemoryDatabase() }
                            try {
                                history to SyncContract.play(memory, history, seed + part * 1_000_000L, (runs + threads - 1) / threads)
                            } finally {
                                memory.forEach { it.close() }
                            }
                        },
                    )
                }
            }
            val failures = parts.map { it.get() }.onEach { (history, result) ->
                println("${history.name}: $result")
                for (failure in result.failures) println("    " + failure.lineSequence().first())
            }.flatMap { it.second.failures }
            assertEquals(emptyList(), failures.take(5), "${failures.size} histories failed")
        } finally {
            pool.shutdownNow()
        }
    }
}
