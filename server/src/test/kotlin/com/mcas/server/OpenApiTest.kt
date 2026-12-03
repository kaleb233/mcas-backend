package com.mcas.server

import com.mcas.core.api.Access
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.Method
import com.mcas.server.typegen.OpenApiGenerator
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.plugin
import io.ktor.server.routing.HttpMethodRouteSelector
import io.ktor.server.routing.RoutingRoot
import io.ktor.server.routing.getAllRoutes
import io.ktor.server.routing.path
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The OpenAPI document matches the code, and the endpoint descriptions match the registered routes. */
class OpenApiTest {
    private val repoRoot: Path = Path.of(System.getProperty("mcas.repoRoot") ?: "..").toAbsolutePath().normalize()

    @Test
    fun `docs openapi json is up to date`() {
        val generated = OpenApiGenerator.generateJson()
        val target = repoRoot.resolve("docs/openapi.json")
        if (System.getenv("UPDATE_OPENAPI") == "1") Files.writeString(target, generated)
        val current = if (Files.exists(target)) Files.readString(target) else ""
        assertEquals(generated, current, "docs/openapi.json is outdated; regenerate it with UPDATE_OPENAPI=1")
    }

    @Test
    fun `every api route has an endpoint description and every description a route`() = withServices { services, _ ->
        var registered: Set<String> = emptySet()
        testApplication {
            application {
                mcasModule(services)
                registered = plugin(RoutingRoot).getAllRoutes().mapNotNull { route ->
                    val method = (route.selector as? HttpMethodRouteSelector)?.method ?: return@mapNotNull null
                    val path = route.path()
                    if (!path.startsWith("/api/")) null else "${method.value} $path"
                }.toSet()
            }
            startApplication()
        }
        val described = Endpoints.all.map { "${it.method.name} ${it.path}" }.toSet()
        assertEquals(Endpoints.all.size, described.size, "two endpoints share method and path")
        assertEquals(emptySet(), registered - described, "routes without an endpoint description")
        assertEquals(emptySet(), described - registered, "endpoint descriptions without a route")
    }

    @Test
    fun `every protected endpoint rejects calls without login`() = apiTest { _, _ ->
        val anonymous = createClient { }
        for (endpoint in Endpoints.all.filter { it.access != Access.PUBLIC }) {
            val path = endpoint.pathWith(*endpoint.pathParams.map { it to "x" }.toTypedArray())
            val response = anonymous.request(path) {
                method = HttpMethod.parse(endpoint.method.name)
                if (endpoint.method != Method.GET) header("X-Requested-With", "mcas")
            }
            assertEquals(HttpStatusCode.Unauthorized, response.status, "$endpoint without login")
        }
    }

    @Test
    fun `served document is the generated one`() = apiTest { client, _ ->
        val served = Json.parseToJsonElement(client.get("/api/openapi.json").bodyAsText()) as JsonObject
        assertEquals(OpenApiGenerator.generate(), served)
    }

    @Test
    fun `every error code server and core answer with is documented`() {
        val literal = Regex("""(?:badRequest|conflict|notFound|ApiException\([^,()]+,)\s*\(?\s*"([a-z_]+)"""")
        val constant = Regex("""ErrorCodes\.([A-Z_]+)""")
        val used = sortedSetOf<String>()
        // The shared services in core answer on the server too (and on the phone with the same codes).
        for (sources in listOf("server/src/main/kotlin", "core/src/main/kotlin")) {
            Files.walk(repoRoot.resolve(sources)).use { files ->
                files.filter { it.toString().endsWith(".kt") }.forEach { file ->
                    val text = Files.readString(file)
                    literal.findAll(text).forEach { used += it.groupValues[1] }
                    constant.findAll(text).forEach { match ->
                        used += ErrorCodes::class.java.getField(match.groupValues[1]).get(null) as String
                    }
                }
            }
        }
        assertTrue(used.size > 10, "scan found too few codes: $used")
        assertEquals(emptySet(), used - ErrorCodes.all.toSet(), "codes missing from ErrorCodes.all")
        val listed = Endpoints.all.flatMap { it.errors }.toSet()
        assertEquals(emptySet(), listed - ErrorCodes.all.toSet(), "endpoint errors missing from ErrorCodes.all")
    }
}
