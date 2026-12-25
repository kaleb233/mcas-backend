package com.mcas.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IdsTest {
    // Fixed vectors (computed independently with Python's uuid.uuid5): every client must produce exactly these.
    @Test
    fun `deterministic ids match the published vectors`() {
        assertEquals("3a22305d-65af-5fa8-9d39-588554e482e8", Ids.PROFILE_ID)
        assertEquals("7c8ce3e1-7f5d-548b-b984-50c97af3f244", Ids.symptomId("flush"))
        assertEquals("795ea554-4dce-523d-9bbe-1ead93869431", Ids.labTestId(SeedCatalog.TRYPTASE))
        assertEquals("44bc7f1c-6c68-5378-8d28-5eeaa1c908fc", Ids.dailyLogId("2026-11-20"))
        assertEquals("8d9bf11c-e077-5e4e-bea4-a60a86d0b0c2", Ids.intakeId("00000000-0000-4000-8000-000000000001", "2026-11-20", "22:00"))
        assertEquals("c3ac46ff-8a46-54ae-bb21-7ff0a002a098", Ids.usualMealEntryId("00000000-0000-4000-8000-000000000001", "2026-11-20"))
    }

    @Test
    fun `an id tells whether it was computed`() {
        assertTrue(Ids.isComputed(Ids.usualMealEntryId(Ids.newId(), "2026-11-20")))
        assertTrue(Ids.isComputed(Ids.dailyLogId("2026-11-20")))
        assertFalse(Ids.isComputed(Ids.newId()))
        assertFalse(Ids.isComputed("not-a-uuid"))
    }

    @Test
    fun `only canonical lowercase uuids are valid row ids`() {
        assertTrue(Ids.isValid(Ids.newId()))
        assertTrue(Ids.isValid(Ids.dailyLogId("2026-11-20")))
        assertFalse(Ids.isValid("7C8CE3E1-7F5D-548B-B984-50C97AF3F244"))
        assertFalse(Ids.isValid("7c8ce3e17f5d548bb98450c97af3f244"))
        assertFalse(Ids.isValid("not-a-uuid"))
        assertFalse(Ids.isValid(""))
    }

    @Test
    fun `seed catalogue is consistent`() {
        assertEquals(SeedCatalog.symptoms.size, SeedCatalog.symptoms.map { it.key }.toSet().size)
        assertEquals(SeedCatalog.labTests.size, SeedCatalog.labTests.map { it.key }.toSet().size)
        assertTrue(SeedCatalog.symptoms.all { it.organSystem in Rules.ORGAN_SYSTEMS })
        assertTrue(Rules.CRITICAL_ORGANS.all { it in Rules.ORGAN_SYSTEMS })
        assertEquals(SeedCatalog.symptoms.size, SeedCatalog.symptoms.map { Ids.symptomId(it.key) }.toSet().size)
    }
}
