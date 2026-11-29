package com.mcas.server.db

import java.sql.Connection
import java.util.UUID

/**
 * Catalogue rows every installation starts with. Ids are UUIDv5 of a fixed namespace and the
 * seed key, so the app (offline) and the server create identical rows; names stay null and are
 * shown localized until the user renames them. A seed is never re-inserted once its id exists,
 * not even when it was deleted.
 */
object Seeds {
    val NAMESPACE: UUID = UUID.fromString("4f6a2c1e-8b3d-4a7f-9e5c-1d2b3c4d5e6f")

    data class SymptomSeed(val key: String, val organSystem: String, val sortOrder: Int)

    val ORGAN_SYSTEMS = listOf("SKIN", "GI", "CARDIO", "RESPIRATORY", "NEURO", "MUSCULOSKELETAL", "GENERAL", "OTHER")

    val symptoms: List<SymptomSeed> = listOf(
        SymptomSeed("flush", "SKIN", 10),
        SymptomSeed("itching", "SKIN", 20),
        SymptomSeed("hives", "SKIN", 30),
        SymptomSeed("angioedema", "SKIN", 40),
        SymptomSeed("rash", "SKIN", 50),
        SymptomSeed("dermatographism", "SKIN", 60),
        SymptomSeed("abdominal_pain", "GI", 10),
        SymptomSeed("diarrhea", "GI", 20),
        SymptomSeed("nausea", "GI", 30),
        SymptomSeed("bloating", "GI", 40),
        SymptomSeed("reflux", "GI", 50),
        SymptomSeed("vomiting", "GI", 60),
        SymptomSeed("tachycardia", "CARDIO", 10),
        SymptomSeed("palpitations", "CARDIO", 20),
        SymptomSeed("dizziness", "CARDIO", 30),
        SymptomSeed("presyncope", "CARDIO", 40),
        SymptomSeed("nasal_congestion", "RESPIRATORY", 10),
        SymptomSeed("runny_nose", "RESPIRATORY", 20),
        SymptomSeed("throat_tightness", "RESPIRATORY", 30),
        SymptomSeed("dyspnea", "RESPIRATORY", 40),
        SymptomSeed("wheezing", "RESPIRATORY", 50),
        SymptomSeed("headache", "NEURO", 10),
        SymptomSeed("brain_fog", "NEURO", 20),
        SymptomSeed("fatigue", "NEURO", 30),
        SymptomSeed("anxiety", "NEURO", 40),
        SymptomSeed("insomnia", "NEURO", 50),
        SymptomSeed("tingling", "NEURO", 60),
        SymptomSeed("joint_pain", "MUSCULOSKELETAL", 10),
        SymptomSeed("muscle_pain", "MUSCULOSKELETAL", 20),
        SymptomSeed("bone_pain", "MUSCULOSKELETAL", 30),
        SymptomSeed("temperature", "GENERAL", 10),
        SymptomSeed("eye_itching", "GENERAL", 20),
        SymptomSeed("malaise", "GENERAL", 30),
    )

    fun symptomId(key: String): String = Ids.uuidV5(NAMESPACE, "symptom:$key").toString()

    /** [unit] only pre-fills new values; reference ranges differ between labs and are entered per value. */
    data class LabTestSeed(val key: String, val category: String, val specimen: String, val unit: String, val sortOrder: Int)

    const val TRYPTASE = "tryptase"

    val labTests: List<LabTestSeed> = listOf(
        LabTestSeed(TRYPTASE, "MAST_CELL", "SERUM", "µg/l", 10),
        LabTestSeed("histamine", "MAST_CELL", "PLASMA", "ng/ml", 20),
        LabTestSeed("n_methylhistamine", "MAST_CELL", "URINE_SPOT", "µg/g Krea", 30),
        LabTestSeed("pgf2a", "MAST_CELL", "URINE_24H", "ng/24h", 40),
        LabTestSeed("pgd2", "MAST_CELL", "PLASMA", "pg/ml", 50),
        LabTestSeed("lte4", "MAST_CELL", "URINE_SPOT", "pg/mg Krea", 60),
        LabTestSeed("kit_d816v", "MAST_CELL", "WHOLE_BLOOD", "%", 70),
        LabTestSeed("dao", "MAST_CELL", "SERUM", "U/ml", 80),
        LabTestSeed("ige_total", "IMMUNE", "SERUM", "kU/l", 10),
        LabTestSeed("crp", "INFLAMMATION", "SERUM", "mg/l", 10),
        LabTestSeed("leukocytes", "BLOOD_COUNT", "WHOLE_BLOOD", "G/l", 10),
        LabTestSeed("eosinophils", "BLOOD_COUNT", "WHOLE_BLOOD", "G/l", 20),
        LabTestSeed("basophils", "BLOOD_COUNT", "WHOLE_BLOOD", "G/l", 30),
        LabTestSeed("hemoglobin", "BLOOD_COUNT", "WHOLE_BLOOD", "g/dl", 40),
        LabTestSeed("platelets", "BLOOD_COUNT", "WHOLE_BLOOD", "G/l", 50),
    )

    fun labTestId(key: String): String = Ids.uuidV5(NAMESPACE, "labtest:$key").toString()

    /** Inserts missing seeds; returns how many were added. */
    fun ensure(conn: Connection, store: RowStore): Int {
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
    private fun insertIfMissing(conn: Connection, store: RowStore, spec: TableSpec, id: String, values: Row): Boolean {
        val exists = conn.queryOne("SELECT 1 FROM ${spec.name} WHERE id = ?", id) { true } == true
        if (exists) return false
        val data = Values.complete(spec, values + mapOf("id" to id, "createdAt" to 0L, "updatedAt" to 0L), null, 0L)
        store.put(conn, spec, data, "seed")
        return true
    }
}
