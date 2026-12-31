import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val repoRoot = rootProject.projectDir.parentFile

/** version.properties at the repository root is the single source of the app version (a.b.c.d); never hardcode one here. */
val versionProps = Properties().apply { File(repoRoot, "version.properties").inputStream().use(::load) }
fun versionPart(key: String): Int = versionProps.getProperty(key)?.trim()?.toIntOrNull() ?: error("version.properties lacks $key")
val appVersionName = "${versionPart("versionMajor")}.${versionPart("versionMinor")}.${versionPart("versionPatch")}.${versionPart("versionBuild")}"
/** CI (the central android release workflows) passes -PversionCodeOverride / -PversionNameOverride; a local build uses the build counter. */
val appVersionCode = (findProperty("versionCodeOverride") as String?)?.let { it.toIntOrNull()?.takeIf { n -> n > 0 } ?: error("versionCodeOverride must be a positive integer, not '$it'") } ?: versionPart("versionBuild").coerceAtLeast(1)
val releaseVersionName = (findProperty("versionNameOverride") as String?)?.also { require(Regex("[0-9]+(\\.[0-9]+){3}").matches(it)) { "versionNameOverride must be a.b.c.d, not '$it'" } } ?: appVersionName
val webOut = layout.buildDirectory.dir("generated/web")

android {
    namespace = "com.hereliesaz.infiniteprompts"
    // Compose 1.13, GeckoView 161, convey 0.10.1 and conveyance-core 0.7.0 are built against compileSdk 37.2. AGP downloads it if the runner lacks it.
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.hereliesaz.infiniteprompts"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = releaseVersionName
        // GeckoView's AAR carries arm64, armv7 and x86_64 (about 250 MB). Phones are arm64; x86_64 serves emulators and CI.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    buildFeatures { buildConfig = true; compose = true }
    // Signing material is injected by the release workflow (KEYSTORE_FILE, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD)
    // and is never committed. Without it the release type stays unsigned, so local and CI smoke builds still work.
    val keystorePath = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.also { require(File(it).isFile) { "KEYSTORE_FILE is set but is not a file; refusing to build an unsigned release" } }
    if (keystorePath != null) {
        signingConfigs.create("release") {
            storeFile = File(keystorePath)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
            // R8 is off until a release build has been launched on a device: 0.1.2 shipped minified and showed a black screen,
            // and minification is one unconfirmed suspect. Re-enable with a launch check on the release APK.
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    sourceSets.getByName("main").assets.srcDir(webOut.get().asFile)
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("com.github.HereLiesAz.AzNavRail:aznavrail-updates-compat:7052fedf07d3235b74c4848ab5284031393c6d5b")
    implementation("com.hereliesaz.infiniteprompts:infinite-prompts-shared")
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    // Orb rendering/morphing and the semantic action model are pinned to their published releases.
    implementation("com.github.HereLiesAz.convey:convey:0.10.1")
    implementation("com.github.HereLiesAz.Conveyance:conveyance-core:0.7.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.webkit:webkit:1.14.0")
    // Firefox's engine (the primary page host); the WebView host remains as a fallback. The AAR carries three ABIs, so ship two.
    implementation("org.mozilla.geckoview:geckoview:161.0.20261130185826")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.30.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
    // Launch test (LaunchTest): the real MainActivity under Robolectric with the Compose test rule.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

/**
 * The only web asset the app carries is the composer adapters, which run inside the provider page
 * (extension/composer.mjs stays JavaScript). The prompt panel is Compose; no PWA, runtime or relay is bundled.
 */
val syncWeb by tasks.registering(Sync::class) {
    into(webOut.map { it.dir("web") })
    from(File(repoRoot, "extension/composer.mjs")) { rename { "composer.js" } }
}
/**
 * The built-in extension GeckoView loads: manifest.json and content.js from android/app/gecko-ext, with the composer
 * adapters (extension/composer.mjs, `export` stripped) prepended to content.js so the content script can call them.
 */
val geckoOut = layout.buildDirectory.dir("generated/gecko")
val syncGecko by tasks.registering {
    val composerFile = File(repoRoot, "extension/composer.mjs")
    val extDir = file("gecko-ext")
    val out = geckoOut.map { it.dir("gecko-ext") }
    inputs.file(composerFile)
    inputs.dir(extDir)
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        File(extDir, "manifest.json").copyTo(File(dir, "manifest.json"))
        File(extDir, "automation.js").copyTo(File(dir, "automation.js"))
        File(dir, "content.js").writeText(composerFile.readText().replace("export ", "") + "\n" + File(extDir, "content.js").readText())
    }
}
android.sourceSets.getByName("main").assets.srcDir(geckoOut.get().asFile)
/** The concept catalog for the structural modes (concept rows, mechanism definitions, sentence vectors), generated by scripts/graph_data.mjs and committed under creativity/data/graph. */
val graphOut = layout.buildDirectory.dir("generated/graph")
val syncGraph by tasks.registering(Sync::class) {
    into(graphOut.map { it.dir("graph") })
    from(File(repoRoot, "creativity/data/graph"))
}
android.sourceSets.getByName("main").assets.srcDir(graphOut.get().asFile)
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(syncWeb, syncGraph, syncGecko) }

/**
 * A signed (publishable) release is built only after the tests, LaunchTest included: the release workflow lives in the
 * central controller and runs no tests of its own. Unsigned smoke builds are not slowed down.
 */
if (System.getenv("KEYSTORE_FILE")?.isNotBlank() == true) {
    tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach { dependsOn("testDebugUnitTest") }
}
