plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("com.mcas.server.ApplicationKt")
    applicationName = "mcas-server"
}

dependencies {
    implementation(project(":core"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.server.forwarded.header)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.sqlite.jdbc)
    implementation(libs.flyway.core)
    implementation(libs.password4j)
    implementation(libs.logback.classic)
    implementation(libs.commons.math3)
    implementation(libs.qrcodegen)

    testImplementation(kotlin("test"))
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Downloads what compiling and packaging need without any sources, so the Docker build keeps the jars in its
// cached dependency layer instead of fetching them from Maven Central on every source change. Kotlin 2.4 compiles
// through kotlinBuildToolsApiClasspath; older setups use kotlinCompilerClasspath – whichever exists is resolved.
// Only external modules: the :core project is compiled later from its sources.
tasks.register("resolveDependencies") {
    val names = setOf(
        "compileClasspath",
        "runtimeClasspath",
        "kotlinBuildToolsApiClasspath",
        "kotlinCompilerClasspath",
        "kotlinCompilerPluginClasspathMain",
    )
    val classpaths = files(
        configurations.matching { it.name in names }.map { configuration ->
            configuration.incoming.artifactView {
                componentFilter { it is org.gradle.api.artifacts.component.ModuleComponentIdentifier }
            }.files
        },
    )
    inputs.files(classpaths)
    doLast { logger.lifecycle("Resolved ${classpaths.files.size} files") }
}

tasks.test {
    useJUnitPlatform()
    // A @Test that returns a value is never run; fail instead of skipping it silently.
    systemProperty("junit.platform.discovery.issue.severity.critical", "WARNING")
    systemProperty("mcas.repoRoot", rootDir.absolutePath)
    environment("UPDATE_TS_TYPES", System.getenv("UPDATE_TS_TYPES") ?: "")
    environment("UPDATE_GOLDEN", System.getenv("UPDATE_GOLDEN") ?: "")
    // The random histories of the sync (SyncContractTest): with another seed or number they are not up to date.
    for (name in listOf("SYNC_RUNS", "SYNC_SEED")) inputs.property(name, System.getenv(name) ?: "")
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
