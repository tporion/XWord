plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.xword.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.xword.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "0.5.2.2"
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("XWORD_KEYSTORE_PATH")
            val ksPass = System.getenv("XWORD_KEYSTORE_PASSWORD")
            val keyAliasVal = System.getenv("XWORD_KEY_ALIAS")
            val keyPassVal = System.getenv("XWORD_KEY_PASSWORD")
            if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank() && !keyAliasVal.isNullOrBlank() && !keyPassVal.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = keyAliasVal
                keyPassword = keyPassVal
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseConfig = signingConfigs.getByName("release")
            signingConfig = if (releaseConfig.storeFile?.exists() == true) {
                releaseConfig
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("bin")
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    // Jetpack Compose Foundation & UI (aligned with Backdrop 2.0.2)
    implementation("org.jetbrains.compose.foundation:foundation-android:1.13.0")
    implementation("org.jetbrains.compose.ui:ui-android:1.13.0")
    implementation("org.jetbrains.compose.ui:ui-graphics-android:1.13.0")

    // Kyant0 AndroidLiquidGlass (iOS 26 real AGSL Liquid Glass refraction + Apple continuous Capsule)
    implementation("io.github.kyant0:backdrop-android:2.0.2")
    implementation("io.github.kyant0:shapes-android:1.2.1")
}
