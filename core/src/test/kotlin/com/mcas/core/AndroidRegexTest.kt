package com.mcas.core

import com.mcas.core.api.Endpoints
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Android compiles regular expressions with ICU, which refuses a brace that is neither escaped nor part of a
 * quantifier such as `{4}`. The JVM accepts a lone "}", so only a phone notices: one in the path placeholder kept every
 * endpoint from loading on Android. Every pattern in core's sources escapes its literal braces.
 */
class AndroidRegexTest {
    private val literal = """(""${'"'}[\s\S]*?""${'"'}|"[^"\\\n]*(?:\\.[^"\\\n]*)*")"""
    private val quotedPattern = Regex("""Regex\(\s*$literal|$literal\.toRegex\(""")
    private val template = Regex("""\$\{[^}]*\}""")
    private val quantifier = Regex("""\{\d+(?:,\d*)?\}""")

    /** The pattern a Kotlin string literal stands for: templates left out, escapes of plain strings resolved. */
    private fun patternOf(literal: String): String {
        val raw = literal.startsWith("\"\"\"")
        val text = literal.removeSurrounding(if (raw) "\"\"\"" else "\"").replace(template, "")
        return if (raw) text else text.replace(Regex("""\\(.)""")) { it.groupValues[1] }
    }

    /** Positions of braces ICU would refuse: not escaped and not a quantifier outside a character class. */
    private fun strayBraces(pattern: String): List<Int> {
        val stray = mutableListOf<Int>()
        var inClass = false
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' -> i++
                c == '{' && !inClass -> {
                    val match = quantifier.find(pattern, i)?.takeIf { it.range.first == i }
                    if (match == null) stray += i else i = match.range.last
                }
                c == '{' || c == '}' -> stray += i
                c == '[' -> inClass = true
                c == ']' -> inClass = false
            }
            i++
        }
        return stray
    }

    @Test
    fun `patterns in core escape every literal brace`() {
        val patterns = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            quotedPattern.findAll(file.readText()).map { match ->
                val literal = match.groupValues[1].ifEmpty { match.groupValues[2] }
                "${file.name}: $literal" to patternOf(literal)
            }
        }.toList()
        assertTrue(patterns.size >= 2, "the scan finds core's patterns: $patterns")
        assertEquals(emptyList(), patterns.filter { (_, pattern) -> strayBraces(pattern).isNotEmpty() }.map { it.first })
    }

    @Test
    fun `the check tells quantifiers and escaped braces from stray ones`() {
        assertEquals(emptyList(), strayBraces(patternOf(""""^[0-9a-f]{8}-[0-9a-f]{4}$"""")))
        assertEquals(emptyList(), strayBraces(patternOf(""""\\{(\\w+)\\}"""")))
        assertEquals(emptyList(), strayBraces(patternOf("\"\"\"" + """a{2,}b{1,3}\{x\}""" + "\"\"\"")))
        assertEquals(emptyList(), strayBraces(patternOf(""""^${'$'}{PREFIX}\\d{2}$"""")))
        assertEquals(listOf(7), strayBraces(patternOf(""""\\{(\\w+)}"""")))
        assertEquals(listOf(1), strayBraces("a{b"))
        assertEquals(listOf(1), strayBraces("[{]"))
    }

    @Test
    fun `endpoints still find and fill their path placeholders`() {
        assertEquals(listOf("date"), Endpoints.day.pathParams)
        assertEquals("/api/days/2026-11-20", Endpoints.day.pathWith("date" to "2026-11-20"))
    }
}
