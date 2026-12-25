import java.io.File
import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.2.20"
    kotlin("plugin.compose") version "2.2.20"
    id("org.jetbrains.compose") version "1.13.0"
}

/** version.properties at the repository root is the single source of the app version (a.b.c.d); never hardcode one here. */
val repoRoot: File = rootDir.parentFile
val versionProps = Properties().apply { File(repoRoot, "version.properties").inputStream().use(::load) }
fun versionPart(key: String): Int = versionProps.getProperty(key)?.trim()?.toIntOrNull() ?: error("version.properties lacks $key")
val appVersionName = "${versionPart("versionMajor")}.${versionPart("versionMinor")}.${versionPart("versionPatch")}.${versionPart("versionBuild")}"
/** The central release workflow passes -PversionNameOverride (a.b.c.d); a local build uses version.properties. */
val releaseVersionName = (findProperty("versionNameOverride") as String?)
    ?.also { require(Regex("[0-9]+(\\.[0-9]+){3}").matches(it)) { "versionNameOverride must be a.b.c.d, not '$it'" } }
    ?: appVersionName

group = "com.hereliesaz.infiniteprompts"
version = releaseVersionName

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

dependencies {
    implementation("com.hereliesaz.infiniteprompts:infinite-prompts-shared")
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    // The embedded Chromium: a real browser with normal sign-in, hosting the provider site. The runtime binaries are
    // downloaded on first launch into the app's data directory (see Main.kt), not bundled in the installer.
    implementation("dev.datlag:kcef:2025.03.23")
    testImplementation(kotlin("test"))
    @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
    testImplementation(compose.uiTest)
}

tasks.test { useJUnitPlatform() }

/** The only web asset the app carries is the composer adapters, which run inside the provider page (extension/composer.mjs stays JavaScript). */
val composerDir = layout.buildDirectory.dir("generated/composer")
val copyComposer by tasks.registering(Copy::class) {
    from(File(repoRoot, "extension/composer.mjs")) { rename { "composer.js" } }
    into(composerDir.map { it.dir("web") })
}
sourceSets.main { resources.srcDir(composerDir) }
tasks.processResources { dependsOn(copyComposer) }

/**
 * Installer versions are MAJOR.MINOR.PATCH (MSI and DEB cannot carry a fourth part) and macOS requires MAJOR >= 1.
 * The full a.b.c.d stays the release tag and the app's own About text; the build part is dropped from the installer only.
 */
fun installerVersion(mac: Boolean): String {
    val parts = releaseVersionName.split('.').map { it.toInt() }
    val major = if (mac && parts[0] == 0) 1 else parts[0]
    return "$major.${parts[1]}.${parts[2]}"
}

compose.desktop {
    application {
        mainClass = "com.hereliesaz.infiniteprompts.desktop.MainKt"
        // JCEF reaches into AWT internals; without these the embedded browser fails on JDK 17+.
        jvmArgs += listOf(
            "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED",
        )
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "InfinitePrompts"
            vendor = "Az"
            description = "A generator of unresolved premises, over the live provider site."
            includeAllModules = true
            packageVersion = installerVersion(mac = false)
            macOS { packageVersion = installerVersion(mac = true); bundleID = "com.hereliesaz.infiniteprompts" }
            windows { menuGroup = "Infinite Prompts"; upgradeUuid = "6f1c1f0e-3d2a-4a53-9c63-8b6a2b1b6a11"; perUserInstall = true }
            linux { packageName = "infinite-prompts"; debMaintainer = "103241502+HereLiesAz@users.noreply.github.com" }
        }
    }
}
