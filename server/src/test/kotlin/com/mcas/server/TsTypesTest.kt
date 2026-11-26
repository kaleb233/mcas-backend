package com.mcas.server

import com.mcas.server.typegen.TypeScriptGenerator
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** Fails when web/src/api/types.gen.ts no longer matches the Kotlin DTOs. */
class TsTypesTest {
    @Test
    fun `web api types are up to date`() {
        val generated = TypeScriptGenerator.generate()
        val target = Fixtures.webTypes
        if (System.getenv("UPDATE_TS_TYPES") == "1") {
            Files.createDirectories(target.parent)
            Files.writeString(target, generated)
        }
        val current = if (Files.exists(target)) Files.readString(target) else ""
        assertEquals(generated, current, "web/src/api/types.gen.ts is outdated; regenerate it with UPDATE_TS_TYPES=1")
    }
}
