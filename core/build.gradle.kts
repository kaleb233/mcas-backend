import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.animalsniffer)
    `java-library`
}

group = "com.mcas"

// Shared with the Android app: plain Kotlin/JVM, no Ktor and no JDBC, and only Java 17 APIs.
kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(libs.kotlinx.serialization.json)
    signature(libs.android.api29.signature) { artifact { type = "signature" } }

    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// -Xjdk-release=17 still lets through Java APIs that Android 10 lacks (List.of, readAllBytes, …); they would only fail
// on the phone. animal-sniffer checks the compiled classes against the app's minSdk.
animalsniffer {
    sourceSets = listOf(project.sourceSets.main.get())
}

tasks.test {
    useJUnitPlatform()
    // A @Test that returns a value is never run; fail instead of skipping it silently.
    systemProperty("junit.platform.discovery.issue.severity.critical", "WARNING")
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
