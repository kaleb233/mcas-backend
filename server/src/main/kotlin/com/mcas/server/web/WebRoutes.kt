package com.mcas.server.web

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.http.content.LocalPathContent
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.nio.file.Files
import java.nio.file.Path

/**
 * Serves the built web app. Hashed assets are cached forever; every other path falls back
 * to index.html (client-side routing), which is never cached so updates show up immediately.
 */
fun Route.webRoutes(webDir: Path?) {
    get("/{path...}") {
        val segments = call.parameters.getAll("path").orEmpty()
        if (segments.firstOrNull() == "api") {
            call.respond(HttpStatusCode.NotFound)
            return@get
        }
        if (webDir == null) {
            call.respondText(
                "MCAS Tracker Server is running, but the web app is not built (set MCAS_WEB_DIR).",
                ContentType.Text.Plain,
            )
            return@get
        }
        val root = webDir.toAbsolutePath().normalize()
        val requested = root.resolve(segments.joinToString("/")).normalize()
        val file = if (requested.startsWith(root) && Files.isRegularFile(requested)) requested else root.resolve("index.html")
        val immutable = file != root.resolve("index.html") && file.startsWith(root.resolve("assets"))
        call.response.header(
            HttpHeaders.CacheControl,
            if (immutable) "public, max-age=31536000, immutable" else "no-cache",
        )
        call.respond(LocalPathContent(file))
    }
}
