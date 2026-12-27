package com.mcas.core.api

import kotlinx.serialization.KSerializer

/** Level of the client API; raised when a change would break clients written against an older level. */
const val API_VERSION = 1

/**
 * Additions within [API_VERSION] (ADR 0020): raised with every new endpoint or field, so a client can tell what an
 * older server lacks. 1 = phase 3a; 2 = protocol constants, `critical` on reactions, suspects count as use;
 * 3 = sync for phones with their own database (`/api/sync`), when a device last synced; 4 = standing medication:
 * phases with clock times that count without an entry, switching them off and on, exceptions, energy in before/after;
 * 5 = the evening answer (how a day compares with usual ones) and usual meals; 6 = trials; 7 = `severe` in the analysis of
 * days, and for triggers also if a reaction had begun before the meal and got severe after it.
 */
const val API_REVISION = 7

enum class Method { GET, POST, PUT, PATCH, DELETE }

/** Who may call an endpoint. */
enum class Access {
    /** No login: server info, setup, login, pairing. */
    PUBLIC,

    /** A web session or a paired device. */
    USER,

    /** A web session only: administrative or destructive (import, backups, password, device management). */
    SESSION,

    /** A paired device only: its own registration. */
    DEVICE,
}

/** Request or response body of an endpoint. */
sealed interface Body<T> {
    /** No body; a response without body is 204 No Content. */
    data object None : Body<Unit>

    /** JSON encoded with [serializer] (the server's JSON settings: defaults and nulls are always written). */
    class Json<T>(val serializer: KSerializer<T>) : Body<T>

    /** Raw bytes such as an uploaded file, a download or an event stream; the handler reads or writes them itself. */
    class Raw(val contentType: String) : Body<Unit>
}

enum class ParamType { STRING, INT, LONG, BOOLEAN, DATE }

class QueryParam(
    val name: String,
    val type: ParamType = ParamType.STRING,
    val required: Boolean = false,
    val description: String = "",
    /** Allowed values, if the parameter is an enumeration. */
    val allowed: List<String> = emptyList(),
)

/**
 * One operation of the REST API: the contract between the server and its clients. The server registers its
 * routes from these descriptions, clients build their calls from them, and the OpenAPI document is generated
 * from them – so all three stay in step.
 */
class Endpoint<I, O>(
    val method: Method,
    /** Full path with `{name}` placeholders, e.g. `/api/drinks/{id}`. */
    val path: String,
    val summary: String,
    /** Area the endpoint belongs to (OpenAPI tag). */
    val tag: String,
    val access: Access,
    val request: Body<I>,
    val response: Body<O>,
    /** Success status: 200, 201 or 204. */
    val status: Int,
    val query: List<QueryParam> = emptyList(),
    /** Error codes this endpoint may answer with besides the general ones (see [ErrorCodes]). */
    val errors: List<String> = emptyList(),
) {
    val pathParams: List<String> = PLACEHOLDER.findAll(path).map { it.groupValues[1] }.toList()

    /** [path] with the placeholders filled in (values are URL-encoded). */
    fun pathWith(vararg params: Pair<String, String>): String {
        val values = params.toMap()
        return PLACEHOLDER.replace(path) { match ->
            val name = match.groupValues[1]
            encodeSegment(values[name] ?: throw IllegalArgumentException("missing path parameter $name"))
        }
    }

    override fun toString() = "$method $path"

    private companion object {
        // Both braces escaped: Android compiles patterns with ICU, which refuses a lone "}" (the JVM accepts it).
        val PLACEHOLDER = Regex("\\{(\\w+)\\}")

        fun encodeSegment(value: String): String = buildString {
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val c = byte.toInt().toChar()
                if (c.isLetterOrDigit() && c.code < 128 || c in "-._~") append(c) else append("%%%02X".format(byte.toInt() and 0xff))
            }
        }
    }
}

/** Create, update and delete of one kind of row: `POST {path}`, `PUT {path}/{id}`, `DELETE {path}/{id}?baseRev=`. */
class Crud<I, D>(
    val create: Endpoint<I, D>,
    val update: Endpoint<I, D>,
    val delete: Endpoint<Unit, Unit>,
)
