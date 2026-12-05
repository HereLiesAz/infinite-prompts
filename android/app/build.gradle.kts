plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val repoRoot = rootProject.projectDir.parentFile
val webOut = layout.buildDirectory.dir("generated/web")

android {
    namespace = "com.hereliesaz.infiniteprompts"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.hereliesaz.infiniteprompts"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.2.0"
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        release {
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
    from(File(repoRoot, "app")) { exclude("browser-runtime/**", "sw.js") }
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
