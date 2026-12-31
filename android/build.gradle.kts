plugins {
    // Matches convey 0.10.1 and conveyance-core 0.7.0, both built with Kotlin 2.5.0; older consumers cannot read their metadata.
    // AGP 9 compiles Kotlin itself, so org.jetbrains.kotlin.android is not applied.
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
