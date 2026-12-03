package com.mcas.core.api

import kotlinx.serialization.json.JsonElement

/**
 * An error with the HTTP [status] it answers with and a stable machine-readable [code] ([ErrorCodes]); clients
 * translate codes to messages. The server sends it as [ErrorDto]; the phone's own database throws the same.
 */
class ApiException(
    val status: Int,
    val code: String,
    override val message: String? = null,
    val details: JsonElement? = null,
) : RuntimeException(message ?: code)

fun badRequest(code: String, message: String? = null): Nothing = throw ApiException(400, code, message)

fun notFound(message: String? = null): Nothing = throw ApiException(404, ErrorCodes.NOT_FOUND, message)

fun conflict(code: String, message: String? = null, details: JsonElement? = null): Nothing =
    throw ApiException(409, code, message, details)
