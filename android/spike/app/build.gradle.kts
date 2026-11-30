plugins {
    id("com.android.application")
}

android {
    // Not the product's package: the spike can never claim com.rimasbac.roadprint on Google Play.
    namespace = "com.rimasbac.roadprint.spike"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rimasbac.roadprint.spike"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.1-spike"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            // collect-native-libs.py already strips the libraries; AGP must not change what was measured.
            keepDebugSymbols += "**/*.so"
        }
    }
}
