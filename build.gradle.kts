buildscript {
    dependencies {
        // AGP'nin yerleşik Kotlin'ini Compose eklentisiyle aynı sürüme getirir.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
