plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Every build gets a higher versionCode automatically (minutes since 2026-01-01),
// so the phone always sees a new build as an update.
val autoVersionCode = ((System.currentTimeMillis() / 60000L) - 29_455_200L).toInt().coerceAtLeast(1)

android {
    namespace = "com.morpheus.deals"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.morpheus.deals"
        minSdk = 29
        targetSdk = 35
        versionCode = autoVersionCode
        versionName = "0.1.$autoVersionCode"
    }

    // One fixed key in the project, so builds from this chat, your PC, or anywhere
    // else can all update each other on the phone.
    signingConfigs {
        create("morpheus") {
            storeFile = file("morpheus-deals.keystore")
            storePassword = "morpheus"
            keyAlias = "morpheusdeals"
            keyPassword = "morpheus"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("morpheus")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("morpheus")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
