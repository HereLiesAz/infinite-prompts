pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // KCEF (the embedded Chromium) resolves its JOGL/GlueGen dependencies from here.
        maven("https://jogamp.org/deployment/maven")
        // otherwise, the creativity engine, which ../shared depends on.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.HereLiesAz.otherwise") }
        }
    }
}
rootProject.name = "infinite-prompts-desktop"

/** Logic shared with Android and the web client lives in ../shared; Gradle substitutes it for its coordinates. */
includeBuild("../shared")
