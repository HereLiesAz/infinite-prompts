plugins {
    // Matches HereLiesAz/ideaz and convey 0.6.0, which is built with Kotlin 2.4.21: a consumer on an older Kotlin cannot read it.
    // AGP 9 compiles Kotlin itself, so org.jetbrains.kotlin.android is not applied.
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
