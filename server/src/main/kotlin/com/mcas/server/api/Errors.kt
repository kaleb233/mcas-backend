package com.mcas.server.api

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Error with a stable machine-readable [code]; the web app translates codes to messages. */
class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String? = null,
    val details: JsonElement? = null,
) : RuntimeException(message ?: code)

@Serializable
data class ErrorDto(
    val error: String,
    val message: String? = null,
    val details: JsonElement? = null,
)

fun badRequest(code: String, message: String? = null): Nothing = throw ApiException(HttpStatusCode.BadRequest, code, message)

fun notFound(message: String? = null): Nothing = throw ApiException(HttpStatusCode.NotFound, "not_found", message)

fun conflict(code: String, message: String? = null, details: JsonElement? = null): Nothing =
    throw ApiException(HttpStatusCode.Conflict, code, message, details)
