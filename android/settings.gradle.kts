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
        exclusiveContent {
            forRepository { maven("https://raw.githubusercontent.com/HereLiesAz/AzNavRail/update-maven/") }
            filter { includeModule("com.github.HereLiesAz.AzNavRail", "aznavrail-updates-compat") }
        }
        google()
        mavenCentral()
        // GeckoView, Firefox's engine: passkeys, extensions and a browser's sign-in compatibility that a stock WebView lacks.
        maven {
            url = uri("https://maven.mozilla.org/maven2/")
            content { includeGroup("org.mozilla.geckoview") }
        }
        // convey and conveyance-core (the UI's design system and action model, as in HereLiesAz/ideaz), and otherwise (the creativity engine, through ../shared).
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.HereLiesAz.convey"); includeGroup("com.github.HereLiesAz.Conveyance"); includeGroup("com.github.HereLiesAz.otherwise") }
        }
    }
}
rootProject.name = "infinite-prompts-android"
include(":app")

/** Logic shared with the web client lives in ../shared; Gradle substitutes it for its coordinates. */
includeBuild("../shared")
