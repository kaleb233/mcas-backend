package com.mcas.server.web

import com.mcas.core.service.Params
import com.mcas.core.api.Access
import com.mcas.core.api.Body
import com.mcas.core.api.Endpoint
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.Method
import com.mcas.server.AppJson
import com.mcas.core.api.ApiException
import com.mcas.core.service.EntryService
import com.mcas.core.service.WriteContext
import com.mcas.core.api.badRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import com.mcas.core.api.Protocol

/** What a handler sees: the decoded body, path and query parameters, and the raw call for headers and files. */
class ApiCall<I>(val call: ApplicationCall, val input: I) : Params {
    override fun path(name: String): String = call.parameters[name] ?: badRequest(ErrorCodes.VALIDATION, "$name is required")

    override fun query(name: String): String? = call.request.queryParameters[name]

    /**
     * Runs blocking JDBC work off the request thread, inside the request's [WriteContext]; fields a merge decided
     * between both sides are reported in `X-Mcas-Conflicts`.
     */
    suspend fun <T> io(block: () -> T): T {
        val context = writeContext()
        val result = withContext(Dispatchers.IO) { WriteContext.within(context, block) }
        if (context.conflicts.isNotEmpty()) {
            call.response.header(Protocol.CONFLICTS_HEADER, context.conflicts.distinct().joinToString(","))
        }
        return result
    }

    private fun writeContext(): WriteContext {
        val headers = call.request.headers
        val deviceId = call.attributes.getOrNull(CallerKey)?.deviceId
        return WriteContext(
            source = deviceId?.let { "device:$it" } ?: EntryService.SOURCE,
            merge = headers[Protocol.MERGE_HEADER] == Protocol.MERGE_FIELDS,
            clientEditedAt = headers[Protocol.EDITED_AT_HEADER]?.toLongOrNull(),
            clientTime = headers[Protocol.CLIENT_TIME_HEADER]?.toLongOrNull(),
        )
    }
}

/**
 * Registers the route of [endpoint]: decodes the JSON body, checks who may call it, runs [handler] and answers with
 * the endpoint's status and JSON. Endpoints with a raw response answer inside the handler.
 */
fun <I, O> Route.serve(endpoint: Endpoint<I, O>, handler: suspend ApiCall<I>.() -> O) {
    route(endpoint.path, endpoint.method.toKtor()) {
        handle {
            checkAccess(call, endpoint.access)
            @Suppress("UNCHECKED_CAST")
            val input: I = when (val request = endpoint.request) {
                is Body.Json -> decode(call, request.serializer)
                Body.None, is Body.Raw -> Unit as I
            }
            val result = ApiCall(call, input).handler()
            when (val response = endpoint.response) {
                Body.None -> call.respond(HttpStatusCode.NoContent)
                is Body.Json -> call.respondText(
                    AppJson.encodeToString(response.serializer, result),
                    ContentType.Application.Json.withCharset(Charsets.UTF_8),
                    HttpStatusCode.fromValue(endpoint.status),
                )
                is Body.Raw -> Unit
            }
        }
    }
}

private fun Method.toKtor(): HttpMethod = when (this) {
    Method.GET -> HttpMethod.Get
    Method.POST -> HttpMethod.Post
    Method.PUT -> HttpMethod.Put
    Method.PATCH -> HttpMethod.Patch
    Method.DELETE -> HttpMethod.Delete
}

/** JSON is always UTF-8 (RFC 8259), whatever charset the request claims. */
private suspend fun <T> decode(call: ApplicationCall, serializer: KSerializer<T>): T {
    val text = call.receive<ByteArray>().decodeToString()
    return try {
        AppJson.decodeFromString(serializer, text)
    } catch (e: SerializationException) {
        throw ApiException(HttpStatusCode.BadRequest.value, ErrorCodes.BAD_REQUEST, e.message)
    } catch (e: IllegalArgumentException) {
        throw ApiException(HttpStatusCode.BadRequest.value, ErrorCodes.BAD_REQUEST, e.message)
    }
}

private fun checkAccess(call: ApplicationCall, access: Access) {
    if (access == Access.PUBLIC) return
    val caller = call.caller
    when (access) {
        Access.SESSION -> if (caller.deviceId != null) {
            throw ApiException(HttpStatusCode.Forbidden.value, ErrorCodes.DEVICE_FORBIDDEN, "not allowed for paired devices")
        }
        Access.DEVICE -> if (caller.deviceId == null) {
            throw ApiException(HttpStatusCode.Forbidden.value, ErrorCodes.DEVICE_ONLY, "only for paired devices")
        }
        else -> Unit
    }
}
