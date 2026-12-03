package com.mcas.server.db

import com.mcas.core.store.queryOne
import com.mcas.core.Ids
import com.mcas.core.Rules
import com.mcas.core.SeedCatalog
import com.mcas.core.store.Sql
import java.util.UUID

/**
 * Inserts the catalogue rows every installation starts with ([SeedCatalog], ids from [Ids]), so the app
 * (offline) and the server create identical rows. A seed is never re-inserted once its id exists, not even
 * when it was deleted.
 */
object Seeds {
    val NAMESPACE: UUID = Ids.SEED_NAMESPACE
    val ORGAN_SYSTEMS = Rules.ORGAN_SYSTEMS
    val symptoms = SeedCatalog.symptoms
    val labTests = SeedCatalog.labTests
    const val TRYPTASE = SeedCatalog.TRYPTASE

    fun symptomId(key: String): String = Ids.symptomId(key)

    fun labTestId(key: String): String = Ids.labTestId(key)

    /** Inserts missing seeds; returns how many were added. */
    fun ensure(conn: Sql, store: RowStore): Int {
        var added = 0
        for (seed in symptoms) {
            val values = mapOf(
                "seedKey" to seed.key, "name" to null, "organSystem" to seed.organSystem, "sortOrder" to seed.sortOrder, "isActive" to true,
            )
            if (insertIfMissing(conn, store, Tables.symptomDefs, symptomId(seed.key), values)) added++
        }
        for (seed in labTests) {
            val values = mapOf(
                "seedKey" to seed.key, "name" to null, "category" to seed.category, "specimen" to seed.specimen,
                "unit" to seed.unit, "sortOrder" to seed.sortOrder, "isActive" to true,
            )
            if (insertIfMissing(conn, store, Tables.labTests, labTestId(seed.key), values)) added++
        }
        return added
    }

    /** A seed whose id exists – even as a tombstone – is never inserted again. */
    private fun insertIfMissing(conn: Sql, store: RowStore, spec: TableSpec, id: String, values: Row): Boolean {
        val exists = conn.queryOne("SELECT 1 FROM ${spec.name} WHERE id = ?", id) { true } == true
        if (exists) return false
        val data = Values.complete(spec, values + mapOf("id" to id, "createdAt" to 0L, "updatedAt" to 0L), null, 0L)
        store.put(conn, spec, data, "seed")
        return true
    }
}
