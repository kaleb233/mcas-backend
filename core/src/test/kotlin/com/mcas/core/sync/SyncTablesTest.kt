package com.mcas.core.sync

import com.mcas.core.api.Body
import com.mcas.core.api.Endpoints
import com.mcas.core.api.Protocol
import com.mcas.core.store.TableSpec
import com.mcas.core.store.Tables
import kotlinx.serialization.descriptors.elementNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncTablesTest {
    private fun table(spec: TableSpec) = SyncTables.byName(spec.name)!!

    /** The API is the contract, not the columns: what a phone sends is the input of the row's own endpoint. */
    @Test
    fun `the synced fields are those of the API`() {
        val bookkeeping = setOf("id", "createdAt", "updatedAt", "baseRev", "rev")
        for (table in SyncTables.all) {
            val api: Set<String> = when (table.spec) {
                Tables.dailyLogs -> Protocol.DailyLogFields.ALL + "date"
                Tables.profile -> (Endpoints.saveProfile.request as Body.Json).serializer.descriptor.elementNames.toSet()
                Tables.intakeExceptions -> (Endpoints.saveIntakeException.request as Body.Json).serializer.descriptor.elementNames.toSet()
                else -> {
                    val crud = table.crud!!
                    val create = (crud.create.request as Body.Json).serializer.descriptor.elementNames.toSet()
                    assertEquals(create, (crud.update.request as Body.Json).serializer.descriptor.elementNames.toSet(), table.name)
                    // Starting a trial is more than its row: what it changes is synced on its own.
                    create + table.readOnly - if (table.spec === Tables.trials) setOf("start") else emptySet()
                }
            }
            assertEquals((api - bookkeeping).sorted(), table.fields.sorted(), table.name)
        }
    }

    @Test
    fun `every field is in one group or attached to others, and entries come before the rows that use them`() {
        for (table in SyncTables.all) {
            assertEquals(table.fields.sorted(), (table.groups.values.flatten() + table.attached.flatMap { it.fields }).sorted(), table.name)
            for (attached in table.attached) for (field in attached.about) assertTrue(table.groupOf(field) != null, "${table.name}.$field")
            for ((group, fields) in table.groups) {
                assertEquals(group, fields.first(), table.name)
                for (field in fields) assertEquals(group, table.groupOf(field))
            }
            for (list in table.sets) assertEquals(listOf(list), table.groups[list], "a list is merged on its own")
        }
        assertNull(table(Tables.drinkEntries).groupOf("noSuchField"))
        val order = SyncTables.all.map { it.name }
        for (table in SyncTables.all) for (fk in table.spec.fks) assertTrue(order.indexOf(fk.refTable) in 0 until order.indexOf(table.name), "${table.name} needs ${fk.refTable} first")
        assertTrue(order.indexOf("food_items") < order.indexOf("meal_entries") && order.indexOf("tags") < order.indexOf("episodes"))
    }

    @Test
    fun `names are the same whatever their case and spaces, things may still differ`() {
        val medications = table(Tables.medicationDefs)
        fun medication(name: String?, unit: String, brand: String? = null) = mapOf("name" to name, "unit" to unit, "brand" to brand)
        assertEquals(medications.nameKey(medication("Cetirizin", "mg")), medications.nameKey(medication(" cetirizin", "MG ")))
        assertTrue(medications.nameKey(medication("Cetirizin", "mg")) != medications.nameKey(medication("Cetirizin", "ml")))
        assertTrue(medications.toldApart(medication("Cetirizin", "mg", "A"), medication("Cetirizin", "mg", "B")))
        assertTrue(!medications.toldApart(medication("Cetirizin", "mg", "A"), medication("Cetirizin", "mg", "a ")))
        assertTrue(!medications.toldApart(medication("Cetirizin", "mg", "A"), medication("Cetirizin", "mg")))
        // A built-in symptom has no name of its own until someone gives it one.
        assertNull(table(Tables.symptomDefs).nameKey(mapOf("name" to null)))
        assertEquals(setOf("containers", "food_items", "symptom_defs", "tags", "medication_defs"), SyncTables.all.filter { it.hasNames }.map { it.name }.toSet())
    }
}
