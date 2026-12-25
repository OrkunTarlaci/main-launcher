import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// İmza anahtarı depoda durmaz; yolu ~/.android/sade-release.properties içinden okunur.
val signingFile = File(System.getProperty("user.home"), ".android/sade-release.properties")
val signing = Properties().apply { if (signingFile.exists()) signingFile.inputStream().use(::load) }

android {
    namespace = "io.github.orkuntarlaci.sade"
    compileSdk { version = release(37) }

    defaultConfig {
        applicationId = "io.github.orkuntarlaci.sade"
        minSdk = 31
        targetSdk = 37
        versionCode = 11
        versionName = "0.1.10"
        buildConfigField("String", "REPO", "\"${providers.gradleProperty("launcher.repo").get()}\"")
    }

    signingConfigs {
        if (signingFile.exists()) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("storePassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug { applicationIdSuffix = ".debug" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    dependenciesInfo { includeInApk = false }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.core.ktx)
    implementation(libs.profileinstaller)
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
}
