import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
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
    compileSdk = 36
    defaultConfig {
        applicationId = "com.hereliesaz.infiniteprompts"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = releaseVersionName
    }
    buildFeatures { buildConfig = true }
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
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    sourceSets.getByName("main").assets.srcDir(webOut)
}

dependencies {
    implementation("com.hereliesaz.infiniteprompts:infinite-prompts-shared")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.webkit:webkit:1.14.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
}

/** The Transformers.js runtime is pinned by the repository's package.json; install it only when absent. */
val installRuntime by tasks.registering(Exec::class) {
    workingDir = repoRoot
    commandLine("npm", "install", "--ignore-scripts", "--no-audit", "--no-fund")
    onlyIf { !File(repoRoot, "node_modules/@huggingface/transformers/dist/transformers.web.min.js").isFile }
}

/** The compiled concept graph and embeddings (scripts/creativity.py). Without it local modes fall back, visibly, to grammar. */
val buildGraph by tasks.registering(Exec::class) {
    workingDir = repoRoot
    commandLine("python3", "scripts/creativity.py", "build")
    onlyIf { !project.hasProperty("skipGraph") && !File(repoRoot, "app/creativity-runtime/index.mjs").isFile }
}

/** Assemble the same static site scripts/model.py publishes, minus the WASM browser, the service worker and the model. */
val syncWeb by tasks.registering(Sync::class) {
    dependsOn(installRuntime, buildGraph)
    into(webOut.map { it.dir("web") })
    // The release workflow drops the signing keystore at app/keystore.jks for the build; it must never be packaged.
    from(File(repoRoot, "app")) { exclude("browser-runtime/**", "sw.js", "**/*.jks", "**/*.keystore", "**/*.p12") }
    from(File(repoRoot, "extension/composer.mjs")) { rename { "composer.js" } }
    from(File(repoRoot, "node_modules/@huggingface/transformers/dist")) {
        include("transformers.web.min.js", "ort-*.mjs", "ort-*.js")
        into("runtime")
    }
    // The WebGPU build of ONNX Runtime's WASM lives in the onnxruntime-web package, not in transformers' dist.
    // model.py does not copy it, so the published site may lack it; the app must carry it.
    from(File(repoRoot, "node_modules/onnxruntime-web/dist")) {
        include("ort-wasm-simd-threaded.jsep.wasm")
        into("runtime")
    }
    from(File(repoRoot, "node_modules/@huggingface/transformers")) {
        include("LICENSE", "LICENSE.md", "NOTICE", "NOTICE.txt")
        into("runtime")
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(syncWeb) }
