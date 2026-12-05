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
    }
}
rootProject.name = "infinite-prompts-android"
include(":app")

/** Logic shared with the web client lives in ../shared; Gradle substitutes it for its coordinates. */
includeBuild("../shared")
