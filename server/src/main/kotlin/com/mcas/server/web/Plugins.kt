package com.mcas.server.web

import com.mcas.core.api.ApiException
import com.mcas.core.api.UserDto
import com.mcas.server.auth.AuthService
import com.mcas.server.auth.DeviceService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.hooks.ResponseBodyReadyForSend
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mcas.core.api.Protocol

const val CSRF_HEADER = Protocol.CSRF_HEADER
const val CSRF_VALUE = Protocol.CSRF_VALUE

private const val CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; " +
    "img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self'; object-src 'none'; " +
    "frame-ancestors 'none'; base-uri 'self'; form-action 'self'"

/**
 * Per-call replacement for the page CSP; an empty string sends none. Headers cannot be removed once
 * appended and a second CSP would only tighten, so the CSP is written when the response is sent.
 */
val CspOverride = AttributeKey<String>("mcasCspOverride")

/** Uploaded images and downloads: never a document that could run anything. */
const val FILE_CSP = "default-src 'none'; style-src 'unsafe-inline'; sandbox"

val SecurityHeaders = createApplicationPlugin("SecurityHeaders") {
    onCall { call ->
        with(call.response.headers) {
            append("X-Content-Type-Options", "nosniff")
            append("X-Frame-Options", "DENY")
            append("Referrer-Policy", "no-referrer")
            append("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
        }
    }
    on(ResponseBodyReadyForSend) { call, _ ->
        val headers = call.response.headers
        if (headers.contains("Content-Security-Policy")) return@on
        val csp = call.attributes.getOrNull(CspOverride) ?: CSP
        if (csp.isNotEmpty()) headers.append("Content-Security-Policy", csp)
    }
}

/**
 * API calls that change state must carry `X-Requested-With: mcas` (the mobile app sends it as well).
 * Browsers never send that header cross-site without a CORS preflight, which the server
 * does not allow, so forged form posts from other sites are rejected.
 */
val CsrfProtection = createApplicationPlugin("CsrfProtection") {
    onCall { call ->
        val method = call.request.httpMethod
        if (method == HttpMethod.Get || method == HttpMethod.Head || method == HttpMethod.Options) return@onCall
        if (!call.request.path().startsWith("/api/")) return@onCall
        if (call.request.headers[CSRF_HEADER] != CSRF_VALUE) {
            throw ApiException(HttpStatusCode.Forbidden.value, "csrf", "missing $CSRF_HEADER header")
        }
    }
}

/** Who is calling: the user, plus the session token (web) or the id of the paired device. */
class Caller(val user: UserDto, val sessionToken: String?, val deviceId: String?) {
    /** Whether the session or device is still valid (long-running streams check it again); does not extend the session. */
    fun stillValid(auth: AuthService, devices: DeviceService): Boolean =
        if (deviceId != null) devices.isActive(deviceId) else auth.isActive(sessionToken)
}

val CallerKey = AttributeKey<Caller>("mcasCaller")

val ApplicationCall.caller: Caller
    get() = attributes.getOrNull(CallerKey) ?: throw ApiException(HttpStatusCode.Unauthorized.value, "unauthorized")

class RequireSessionConfig {
    lateinit var auth: AuthService
    lateinit var devices: DeviceService
}

private val RequireSession = createRouteScopedPlugin("RequireSession", ::RequireSessionConfig) {
    val auth = pluginConfig.auth
    val devices = pluginConfig.devices
    onCall { call ->
        // Only our own tokens: a reverse proxy may pass its own bearer token along, the browser's cookie still counts.
        val bearer = call.request.headers[HttpHeaders.Authorization]
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substring(7)?.trim()
            ?.takeIf { it.startsWith(Protocol.TOKEN_PREFIX) }
        if (bearer != null) {
            val device = withContext(Dispatchers.IO) { devices.authenticate(bearer) }
                ?: throw ApiException(HttpStatusCode.Unauthorized.value, "unauthorized")
            call.attributes.put(CallerKey, Caller(device.user, null, device.deviceId))
            return@onCall
        }
        val token = call.request.cookies[AuthService.COOKIE]
        val user = withContext(Dispatchers.IO) { auth.authenticate(token) }
            ?: throw ApiException(HttpStatusCode.Unauthorized.value, "unauthorized")
        call.attributes.put(CallerKey, Caller(user, token!!, null))
    }
}

private object AuthenticatedSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int): RouteSelectorEvaluation =
        RouteSelectorEvaluation.Transparent

    override fun toString(): String = "(authenticated)"
}

/** Routes inside require a session cookie or a device token (`Authorization: Bearer`); see [caller]. */
fun Route.authenticated(auth: AuthService, devices: DeviceService, build: Route.() -> Unit): Route {
    val route = createChild(AuthenticatedSelector)
    route.install(RequireSession) {
        this.auth = auth
        this.devices = devices
    }
    route.build()
    return route
}
