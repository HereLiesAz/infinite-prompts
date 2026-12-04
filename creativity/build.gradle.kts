import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    kotlin("multiplatform") version "2.1.21"
    `maven-publish`
}

group = "com.hereliesaz"
version = "0.1.0"

kotlin {
    jvm()
    js(IR) {
        browser()
        useEsModules()
        binaries.executable()
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
