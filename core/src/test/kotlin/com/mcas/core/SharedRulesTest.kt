package com.mcas.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Rules that server and app must apply identically. */
class SharedRulesTest {
    @Test
    fun `pairing links survive the round trip and read typed codes like the server`() {
        val link = PairingLink("https://mcas.example.org:8443/base path", "ABCD2345")
        assertEquals("mcas://pair?v=1&url=https%3A%2F%2Fmcas.example.org%3A8443%2Fbase+path&code=ABCD2345", link.toUri())
        assertEquals(link, PairingLink.parse(link.toUri()))
        assertEquals("AB1D0123", PairingLink.parse("MCAS://pair?v=1&url=http%3A%2F%2F192.168.1.20%3A8420&code=ab-ld-o123")!!.code)
        assertEquals("http://192.168.1.20:8420", PairingLink.parse("mcas://pair?code=X1&v=1&url=http%3A%2F%2F192.168.1.20%3A8420")!!.serverUrl)
    }

    @Test
    fun `links of other versions or without an http address are refused`() {
        assertNull(PairingLink.parse("mcas://pair?v=2&url=https%3A%2F%2Fa&code=X"))
        assertNull(PairingLink.parse("mcas://pair?v=1&url=ftp%3A%2F%2Fa&code=X"))
        assertNull(PairingLink.parse("mcas://pair?v=1&url=https%3A%2F%2Fa"))
        assertNull(PairingLink.parse("https://example.org/?v=1&url=https%3A%2F%2Fa&code=X"))
        assertNull(PairingLink.parse(""))
    }

    @Test
    fun `times of a night before noon lie on the next calendar day`() {
        val zone = ZoneId.of("Europe/Berlin")
        val evening = LocalDate.of(2026, 11, 20)
        fun at(time: String) = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(NightTime.timestamp(evening, LocalTime.parse(time), zone)), zone)
        assertEquals(LocalDate.of(2026, 11, 20), at("23:15").toLocalDate())
        assertEquals(LocalDate.of(2026, 11, 21), at("00:30").toLocalDate())
        assertEquals(LocalDate.of(2026, 11, 21), at("11:59").toLocalDate())
        assertEquals(LocalDate.of(2026, 11, 20), at("12:00").toLocalDate())
        assertEquals(LocalTime.of(3, 0), at("03:00").toLocalTime())
    }

    @Test
    fun `a doctor is advised from grade 3 or with airways or circulation`() {
        assertTrue(Rules.discussWithDoctor(3, emptyList()))
        assertTrue(Rules.discussWithDoctor(4, listOf("SKIN")))
        assertTrue(Rules.discussWithDoctor(1, listOf("SKIN", "RESPIRATORY")))
        assertTrue(Rules.discussWithDoctor(null, listOf("CARDIO")))
        assertFalse(Rules.discussWithDoctor(2, listOf("SKIN", "GI")))
        assertFalse(Rules.discussWithDoctor(null, emptyList()))
    }

    @Test
    fun `the ramp-up offered for a new medication depends on its kind and is always allowed`() {
        assertEquals(listOf(28, 14, 7, 7, 0, 0), listOf("STABILIZER", "LEUKOTRIENE", "H1", "H2", "EMERGENCY", null).map(Rules::defaultRampUp))
        for (kind in Rules.MEDICATION_KINDS) assertTrue(Rules.defaultRampUp(kind).toLong() in Rules.RAMP_UP_DAYS)
    }
}
