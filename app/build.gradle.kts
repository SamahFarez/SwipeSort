plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.swipesort.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.swipesort.app"
        minSdk = 30          // Android 11+
        targetSdk = 35
        // versionCode = GitHub run number, so every build installs over the previous one (and Athar matches tag v<number>)
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "3.3"
    }

    // Same signing key for every build: keystore/debug.keystore (never replace it)
    val fixedKeystore = rootProject.file("keystore/debug.keystore")
    if (fixedKeystore.exists()) {
        signingConfigs {
            create("fixedKey") {
                storeFile = fixedKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            if (fixedKeystore.exists()) signingConfig = signingConfigs.getByName("fixedKey")
        }
        release {
            isMinifyEnabled = false
            if (fixedKeystore.exists()) signingConfig = signingConfigs.getByName("fixedKey")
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
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
}
