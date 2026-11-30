package com.mcas.core

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The pairing link the web app shows as a QR code: `mcas://pair?v=1&url=<server address>&code=<one-time code>`.
 * Android-safe on purpose (charset by name: the `Charset` overloads need API 33).
 */
data class PairingLink(val serverUrl: String, val code: String) {
    fun toUri(): String = "$SCHEME://$HOST?v=$VERSION&url=${URLEncoder.encode(serverUrl, "UTF-8")}&code=$code"

    companion object {
        const val SCHEME = "mcas"
        const val HOST = "pair"
        const val VERSION = 1

        /** The link, or null if [text] is not a pairing link of a version this code understands. */
        fun parse(text: String): PairingLink? {
            val trimmed = text.trim()
            val prefix = "$SCHEME://$HOST?"
            if (!trimmed.startsWith(prefix, ignoreCase = true)) return null
            val params = trimmed.substring(prefix.length).split('&').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null else part.substring(0, eq) to runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrNull()
            }.toMap()
            if (params["v"] != VERSION.toString()) return null
            val url = params["url"]?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return null
            val code = params["code"]?.let(::normalizeCode)?.takeIf { it.isNotEmpty() } ?: return null
            return PairingLink(url, code)
        }

        /** Upper case without separators; I and L read as 1, O as 0 (Crockford Base32, as the server checks it). */
        fun normalizeCode(raw: String): String =
            raw.uppercase().filterNot { it == '-' || it.isWhitespace() }.map {
                when (it) {
                    'I', 'L' -> '1'
                    'O' -> '0'
                    else -> it
                }
            }.joinToString("")
    }
}
