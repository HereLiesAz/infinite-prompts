import java.util.Properties
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    kotlin("multiplatform") version "2.2.20"
}

group = "com.hereliesaz.infiniteprompts"
// The single version source is the repository's version.properties (a.b.c.d).
version = Properties().apply { file("../version.properties").inputStream().use(::load) }.let {
    listOf("versionMajor", "versionMinor", "versionPatch", "versionBuild").joinToString(".") { k -> it.getProperty(k).trim() }
}

/**
 * Logic shared by the PWA and the Android app. commonMain holds the single source of truth;
 * jvm serves Android, wasmJs serves the web. The Compose UI joins this module in a later step.
 */
kotlin {
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    sourceSets {
        // The creativity engine (ranking, synthesis prompts) has one source of truth; the JVM clients compile it in.
        commonMain { kotlin.srcDir("../creativity/src/commonMain/kotlin") }
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
        }
    }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }
