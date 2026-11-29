package com.mcas.server.analysis

import java.math.BigDecimal

/**
 * Lab units as printed on reports. Values are always stored as entered; the conversions here only
 * feed charts and the tryptase rule. They are purely dimensional – SI prefixes and identical
 * spellings (µg/l = ng/ml, G/l = /nl, kU/l = U/ml) – so every factor is a power of ten and exact.
 * Mass ↔ molar conversions would need molar masses and are never made: such values stay separate.
 */
object LabUnits {
    /** [dimension] like "MASS/VOLUME"; a value times 10^[exp10] is in the dimension's base unit (g, mol, U, count per l, g, mol, day). */
    data class ParsedUnit(val dimension: String, val exp10: Int)

    private enum class Kind { MASS, AMOUNT, ACTIVITY, HDU, COUNT, VOLUME, TIME }

    private data class Part(val kind: Kind, val exp10: Int)

    const val PERCENT = "PERCENT"

    private val numerators: Map<String, Part> = buildMap {
        mapOf("g" to 0, "mg" to -3, "µg" to -6, "ng" to -9, "pg" to -12).forEach { (k, e) -> put(k, Part(Kind.MASS, e)) }
        mapOf("mol" to 0, "mmol" to -3, "µmol" to -6, "nmol" to -9, "pmol" to -12).forEach { (k, e) -> put(k, Part(Kind.AMOUNT, e)) }
        // U and IU (German IE) are treated as the same unit – labs mix kU/l and IU/ml for IgE.
        for ((prefix, e) in mapOf("" to 0, "k" to 3, "m" to -3, "µ" to -6)) {
            for (unit in listOf("u", "iu", "ie")) put(prefix + unit, Part(Kind.ACTIVITY, e))
        }
        // Histamine-degrading units of the DAO test are not enzyme units; they only match themselves.
        put("hdu", Part(Kind.HDU, 0))
        mapOf(
            "" to 0, "1" to 0, "zellen" to 0, "cells" to 0, "tsd" to 3, "tausend" to 3, "mio" to 6, "mrd" to 9,
            "giga" to 9, "gpt" to 9, "tera" to 12, "tpt" to 12, "10^3" to 3, "10^6" to 6, "10^9" to 9, "10^12" to 12,
        ).forEach { (k, e) -> put(k, Part(Kind.COUNT, e)) }
    }

    private val denominators: Map<String, Part> = buildMap {
        mapOf("l" to 0, "dl" to -1, "ml" to -3, "µl" to -6, "mm3" to -6, "nl" to -9, "pl" to -12)
            .forEach { (k, e) -> put(k, Part(Kind.VOLUME, e)) }
        mapOf("g" to 0, "mg" to -3).forEach { (k, e) -> put(k, Part(Kind.MASS, e)) }
        mapOf("mol" to 0, "mmol" to -3).forEach { (k, e) -> put(k, Part(Kind.AMOUNT, e)) }
        listOf("24h", "d", "tag", "24std", "24stunden").forEach { put(it, Part(Kind.TIME, 0)) }
    }

    /** "µg/g Krea", "mcg/g creatinine": the creatinine word does not change the unit – users often leave it out. */
    private val creatinine = Regex("""(?i)[\s.\-(]*(kreatinin|kreat|krea|creatinine|creat|crea|cr)\.?\)?\s*$""")

    private val superscripts = mapOf('⁰' to '0', '¹' to '1', '²' to '2', '³' to '3', '⁴' to '4', '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9')

    private val power = Regex("""^10(?:\^|e|\*\*|\*)?(\d{1,2})$""")

    /** Null when the unit is unknown; such values form their own series and are never converted. */
    fun parse(raw: String?): ParsedUnit? {
        val text = raw?.replace('μ', 'µ')?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.startsWith("%")) return ParsedUnit(PERCENT, 0)
        val slash = text.indexOf('/')
        if (slash < 0) return null
        val num = numerator(text.substring(0, slash)) ?: return null
        val den = denominator(text.substring(slash + 1)) ?: return null
        return ParsedUnit("${num.kind}/${den.kind}", num.exp10 - den.exp10)
    }

    /** Exact conversion between units of the same dimension; null when they are not comparable. */
    fun convert(value: BigDecimal, from: ParsedUnit, to: ParsedUnit): BigDecimal? =
        if (from.dimension != to.dimension) null else value.scaleByPowerOfTen(from.exp10 - to.exp10).stripTrailingZeros()

    fun convert(value: Double, from: String?, to: String?): BigDecimal? {
        val source = parse(from) ?: return null
        val target = parse(to) ?: return null
        return convert(BigDecimal.valueOf(value), source, target)
    }

    fun comparable(a: String?, b: String?): Boolean {
        val x = parse(a) ?: return false
        val y = parse(b) ?: return false
        return x.dimension == y.dimension
    }

    private fun numerator(raw: String): Part? {
        val trimmed = raw.trim().trimStart('x', 'X', '×', '*').trim()
        // Only the numerator's case matters: G/l (giga cells) is not g/l (grams).
        when (trimmed) {
            "G" -> return Part(Kind.COUNT, 9)
            "T" -> return Part(Kind.COUNT, 12)
        }
        var token = normalizeSuperscripts(trimmed).lowercase().replace(" ", "").trimEnd('.')
        power.matchEntire(token)?.let { token = "10^${it.groupValues[1]}" }
        return numerators[micro(token)]
    }

    private fun denominator(raw: String): Part? {
        val token = normalizeSuperscripts(creatinine.replace(raw, "")).lowercase().replace(" ", "").trimEnd('.')
        return denominators[micro(token)]
    }

    private fun normalizeSuperscripts(text: String): String {
        val digits = text.map { superscripts[it] ?: it }.joinToString("")
        // "10⁹" became "109": put the exponent marker back so the power pattern sees it.
        return if (text.any { it in superscripts.keys } && digits.startsWith("10")) "10^" + digits.substring(2) else digits
    }

    /** "ug", "mcg", "umol", "ul": u/mc mean µ only directly before g, mol, l, U or IU. */
    private fun micro(token: String): String {
        val rest = when {
            token.startsWith("mc") -> token.substring(2)
            token.startsWith("u") && token.length > 1 -> token.substring(1)
            else -> return token
        }
        return if (rest in setOf("g", "mol", "l", "u", "iu", "ie")) "µ$rest" else token
    }
}
