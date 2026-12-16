// AGP 9 bringt Kotlin eingebaut mit (Standard KGP 2.2.10 bei AGP 9.0 bis 9.5).
// Fuer Kotlin 2.5 wird die KGP-Version hier explizit gesetzt.
buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
