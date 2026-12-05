import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    kotlin("multiplatform") version "2.2.20"
}

group = "com.hereliesaz.infiniteprompts"
version = "0.2.0"

/**
 * Logic shared by the PWA and the Android app. commonMain holds the single source of truth;
 * jvm serves Android, wasmJs serves the web. The Compose UI joins this module in a later step.
 */
kotlin {
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    sourceSets {
        commonMain.dependencies { api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0") }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }
