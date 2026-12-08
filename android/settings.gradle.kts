pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // convey and conveyance-core, the UI's design system and action model (as in HereLiesAz/ideaz).
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.HereLiesAz.convey"); includeGroup("com.github.HereLiesAz.Conveyance") }
        }
    }
}
rootProject.name = "infinite-prompts-android"
include(":app")

/** Logic shared with the web client lives in ../shared; Gradle substitutes it for its coordinates. */
includeBuild("../shared")
