plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.rimasbac.roadprint"
    // Compose 1.13 libraries need compileSdk 37.1+ (AAR metadata); targetSdk stays 36.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.rimasbac.roadprint"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    buildTypes {
        debug {
            // Never mistaken for the product: its own ID and the label "RoadPrint (dev)".
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        // places.rpgeo, roads.rpgeo, areas.rppl straight from the core, not copied.
        getByName("main").assets.srcDirs("../../RoadPrintCore/Sources/RoadPrintCore/Resources")
        // The sample trip for "Add sample trip" (debug only; CI copies it here).
        getByName("debug").assets.srcDirs("src/debug/sampleAssets")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            // CI strips the libraries before packaging (android/scripts/collect-native-libs.py).
            keepDebugSymbols += "**/*.so"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Android reports altitude above the WGS84 ellipsoid; the core expects sea level (ADR 0007).
    implementation("androidx.core:core-location-altitude:1.0.1")
}
