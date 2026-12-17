// AGP 9 ships built-in Kotlin (default KGP 2.2.10 for AGP 9.0 to 9.5).
// The KGP version is pinned here explicitly to get Kotlin 2.5.
buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.roborazzi) apply false
}
