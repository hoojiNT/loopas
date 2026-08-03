buildscript {
    dependencies {
        // Pins the Kotlin compiler used by AGP 9's built-in Kotlin compilation.
        // There is no `org.jetbrains.kotlin.android` plugin under built-in Kotlin —
        // without this, AGP would silently floor at its own default Kotlin version.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.20")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt.android.gradle.plugin) apply false
}
