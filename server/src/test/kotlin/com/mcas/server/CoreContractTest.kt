package com.mcas.server

import com.mcas.core.contract.CoreContract
import com.mcas.server.db.Database
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Core's contract (ADR 0021) on the server's SQLite: JDBC and the schema Flyway builds. The phone runs the same cases
 * on its bundled SQLite. The transcript of the client scenario is recorded here; after an intended change,
 * UPDATE_GOLDEN=1 rewrites it together with the golden file of the HTTP scenario.
 */
class CoreContractTest {
    private val repoRoot: Path = Path.of(System.getProperty("mcas.repoRoot") ?: "..").toAbsolutePath().normalize()
    private val recorded: Path = repoRoot.resolve("core/src/testFixtures/resources${CoreContract.TRANSCRIPT}")

    /** A database as the server opens it: migrated by Flyway, no rows. */
    private fun <T> withDatabase(block: (Database) -> T): T {
        val dir = Files.createTempDirectory("mcas-contract-")
        val db = Database(dir.resolve("mcas.db")).apply { start() }
        try {
            return block(db)
        } finally {
            db.close()
            dir.toFile().deleteRecursively()
        }
    }

    @TestFactory
    fun `core keeps its contract on the server's database`(): List<DynamicTest> =
        CoreContract.cases.map { case -> DynamicTest.dynamicTest(case.name) { withDatabase { case.check(it) } } }

    @Test
    fun `the client scenario on core answers and stores as recorded`() {
        val transcript = withDatabase { CoreContract.transcript(it) }
        val update = System.getenv("UPDATE_GOLDEN") == "1"
        if (update) {
            Files.createDirectories(recorded.parent)
            Files.writeString(recorded, transcript)
        }
        val expected = if (Files.exists(recorded)) Files.readString(recorded) else ""
        assertEquals(expected, transcript, "the client scenario on core changed; if intended, rewrite it with UPDATE_GOLDEN=1")
        // The phone reads the transcript from the classpath (copied there before this run, so not after an update).
        if (!update) assertEquals(expected, CoreContract.recorded(), "the transcript in core's test fixtures")
    }
}
