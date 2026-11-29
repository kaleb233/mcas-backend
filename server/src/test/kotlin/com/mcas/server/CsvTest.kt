package com.mcas.server

import com.mcas.server.importexport.Csv
import kotlin.test.Test
import kotlin.test.assertEquals

class CsvTest {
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
