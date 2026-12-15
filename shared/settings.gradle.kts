pluginManagement { repositories { gradlePluginPortal(); google(); mavenCentral() } }
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        // otherwise, the creativity engine (JitPack builds its tags from source).
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.HereLiesAz.otherwise") }
        }
    }
}
rootProject.name = "infinite-prompts-shared"
