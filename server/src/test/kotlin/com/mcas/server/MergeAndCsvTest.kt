package com.mcas.server

import com.mcas.server.importexport.Csv
import com.mcas.server.merge.ThreeWayMerge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MergeAndCsvTest {
    @Test
    fun `one-sided changes win, both-sided changes go to the newer side`() {
        val base = mapOf("a" to 1L, "b" to "x", "c" to null)
        val server = mapOf("a" to 1L, "b" to "web", "c" to null, "updatedAt" to 100L)
        val incoming = mapOf("a" to 2L, "b" to "x", "c" to null, "updatedAt" to 200L)
        val result = ThreeWayMerge.merge(base, server, incoming, 200L, 100L)
        assertEquals(2L, result.merged["a"])
        assertEquals("web", result.merged["b"])
        assertTrue(result.conflicts.isEmpty())
        assertTrue(result.changed)

        val both = ThreeWayMerge.merge(base, server, mapOf("b" to "phone"), 50L, 100L)
        assertEquals("web", both.merged["b"])
        assertEquals(listOf("b"), both.conflicts)
        val bothNewer = ThreeWayMerge.merge(base, server, mapOf("b" to "phone"), 150L, 100L)
        assertEquals("phone", bothNewer.merged["b"])
    }

    @Test
    fun `missing base keeps server-only values and fields unknown to the source`() {
        val server = mapOf("name" to "Tomate", "tolerance" to "AVOID", "updatedAt" to 10L)
        val incoming = mapOf("name" to "Tomate", "updatedAt" to 5L)
        val result = ThreeWayMerge.merge(null, server, incoming, 5L, 10L)
        assertFalse(result.changed)
        assertEquals("AVOID", result.merged["tolerance"])
    }

    @Test
    fun `numbers compare by value across types`() {
        val result = ThreeWayMerge.merge(mapOf("w" to 72L), mapOf("w" to 72.0), mapOf("w" to 72.0), 1, 1)
        assertFalse(result.changed)
    }

    @Test
    fun `set merge applies additions and removals relative to base`() {
        val merged = ThreeWayMerge.mergeSets(listOf("a", "b"), listOf("a", "b", "web"), listOf("b", "phone"))
        assertEquals(listOf("b", "phone", "web"), merged)
    }

    @Test
    fun `csv round trip keeps quotes, commas, line breaks and nulls`() {
        val record = listOf("plain", "with, comma", "with \"quote\"", "multi\nline", null, "", "Ärger 😅")
        val text = Csv.formatRecord(record) + "\n" + Csv.formatRecord(listOf("x", null)) + "\n"
        val parsed = Csv.parse(text)
        assertEquals(2, parsed.size)
        assertEquals(listOf("plain", "with, comma", "with \"quote\"", "multi\nline", null, null, "Ärger 😅"), parsed[0])
        assertEquals(listOf("x", null), parsed[1])
    }

    @Test
    fun `csv parser accepts crlf and a quoted empty field`() {
        val parsed = Csv.parse("a,b\r\n\"\",2\r\n")
        assertEquals(listOf(listOf("a", "b"), listOf("", "2")), parsed)
    }
}
