import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    // Typed core results (core/contract), checked against android/contract/fixtures.
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.rimasbac.roadprint"
    // Compose 1.13 libraries need compileSdk 37.1+ (AAR metadata); targetSdk stays 36.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // The Play Console app (board, 2026-12-02). It can never change after the first upload. The Kotlin
        // package (namespace) stays com.rimasbac.roadprint.
        applicationId = "com.roadprint.app"
        minSdk = 29
        targetSdk = 36
        // CI passes a rising number (ROADPRINT_VERSION_CODE, the run number); Play rejects a code it has seen.
        versionCode = (System.getenv("ROADPRINT_VERSION_CODE") ?: "1").toInt()
        // The iOS marketing version (project.yml MARKETING_VERSION).
        versionName = "1.0.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        // RevenueCat's public Android SDK key (goog_…), injected by CI from the REVENUECAT_ANDROID_KEY secret like
        // iOS REVENUECAT_PUBLIC_KEY. Empty: nothing can be bought and the paywall says Pro isn't available.
        buildConfigField("String", "REVENUECAT_ANDROID_KEY",
            "\"" + (System.getenv("REVENUECAT_ANDROID_KEY") ?: "").replace("\"", "") + "\"")
        // Closed-test builds only (android-app input tester_pro, like iOS RP_TESTER_PRO / ROA-124): every install of
        // this build gets Pro without the paywall until TESTER_PRO_UNTIL, 90 days after the build. Android can't tell a
        // closed-test install from a store install, so such a build must never reach production; the end date limits
        // the damage if one ever does (docs/android/PLAY_RELEASE.md, Tester Pro).
        val testerPro = System.getenv("RP_TESTER_PRO") == "YES"
        buildConfigField("boolean", "TESTER_PRO", testerPro.toString())
        buildConfigField("long", "TESTER_PRO_UNTIL",
            if (testerPro) "${System.currentTimeMillis() + 90L * 24 * 60 * 60 * 1000}L" else "0L")
    }

    // The upload key (Play App Signing re-signs for the store). Only from the environment: CI decodes the
    // board's GitHub secrets into a file; it is never in the repo (AGENTS.md §8, docs/android/PLAY_RELEASE.md).
    val uploadKeystore = System.getenv("ANDROID_UPLOAD_KEYSTORE")?.let(::File)?.takeIf { it.isFile }
    signingConfigs {
        if (uploadKeystore != null) create("upload") {
            storeFile = uploadKeystore
            storePassword = System.getenv("ANDROID_UPLOAD_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_UPLOAD_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_UPLOAD_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            // Never mistaken for the product: its own ID and the label "RoadPrint (dev)".
            applicationIdSuffix = ".debug"
        }
        release {
            // No shrinking yet: JNI, reflection-free serialization and AndroidSVG would need keep rules, and the
            // app's own code is small next to the Swift libraries. Revisit before production.
            isMinifyEnabled = false
            if (uploadKeystore != null) signingConfig = signingConfigs.getByName("upload")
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
        // The core contract fixtures (android/contract/fixtures) for the JVM unit tests.
        getByName("test").resources.srcDirs("../contract")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            // CI strips the libraries before packaging (android/scripts/collect-native-libs.py).
            keepDebugSymbols += "**/*.so"
        }
    }
}

// The iOS fonts (App/Resources/Fonts) as Android font resources, copied at build time so the repo holds
// one copy: Inter-400.ttf → res/font/inter_400.ttf, BarlowCondensed-700.ttf → barlowcondensed_700.ttf.
val fontRes = layout.buildDirectory.dir("generated/fontRes")
val copyFonts = tasks.register<Sync>("copyFonts") {
    from("../../App/Resources/Fonts/Inter") { include("*.ttf"); into("font") }
    from("../../App/Resources/Fonts/BarlowCondensed") { include("*.ttf"); into("font") }
    // The iOS app icon (1024 px, rendered with its glow) as the launcher icon, and the BrandMark image.
    from("../../App/Assets.xcassets/AppIcon.appiconset") { include("AppIcon.png"); into("mipmap-xxxhdpi") }
    from("../../App/Assets.xcassets/BrandMark.imageset") { include("BrandMark.png"); into("drawable-nodpi") }
    into(fontRes)
    rename { name ->
        when (name) {
            "AppIcon.png" -> "ic_launcher.png"
            "BrandMark.png" -> "brand_mark.png"
            else -> name.lowercase().replace('-', '_')
        }
    }
}
android.sourceSets.getByName("main").res.srcDir(fontRes.get().asFile)

// Design assets as on iOS: road-sign SVG templates and signs.json (assets/roadsigns/), the brand mark
// (assets/brand/), straight from Design/.
val signAssets = layout.buildDirectory.dir("generated/signAssets")
val copyRoadSigns = tasks.register<Sync>("copyRoadSigns") {
    from("../../Design/road-signs") { include("*.svg", "signs.json"); into("roadsigns") }
    // The share-sheet style thumbnails (iOS App/Resources/ShareStyles).
    from("../../App/Resources/ShareStyles") { include("*.jpg"); into("sharestyles") }
    // The Print card's sample backdrops (iOS App/Resources/ShareBackdrops).
    from("../../App/Resources/ShareBackdrops") { include("*.jpg"); into("sharebackdrops") }
    // The Terrain card's land-cover raster (iOS App/Resources/Terrain, Natural Earth I; ADR 0006).
    from("../../App/Resources/Terrain") { include("*.png"); into("terrain") }
    into(signAssets)
}
android.sourceSets.getByName("main").assets.srcDir(signAssets.get().asFile)
tasks.named("preBuild") { dependsOn(copyFonts, copyRoadSigns) }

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
    // Draws the road-sign SVG templates (Design/road-signs) exactly as iOS does; Apache 2.0, no transitive deps.
    implementation("com.caverock:androidsvg-aar:1.4")
    // Privacy policy and Support open in an in-app browser tab, as iOS uses SFSafariViewController (AndroidX, Apache 2.0).
    implementation("androidx.browser:browser:1.8.0")
    // Decodes the core's JSON into typed classes (core/contract) and fails on any field the two sides disagree on
    // (ADR 0009 §3.2); JetBrains, Apache 2.0, the official Kotlin serialization runtime.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // The Print card over the driver's own video (share/PrintVideo.kt): decode, crop to 1080 × 1920, overlay the card on
    // every frame, keep the sound, encode H.264. AndroidX Media3 (Google, Apache 2.0); MediaCodec by hand would mean a
    // GL compositor, rotation and audio muxing of our own (iOS uses AVFoundation for the same).
    implementation("androidx.media3:media3-transformer:1.6.1")
    implementation("androidx.media3:media3-effect:1.6.1")
    implementation("androidx.media3:media3-common:1.6.1")

    // Pro through Google Play Billing (AGENTS.md §7.4: RevenueCat entitlements, pre-approved; MIT). The same
    // RevenueCat project as iOS, entitlement "pro" (docs/pro.md, docs/release/RELEASE_SETUP.md part B).
    implementation("com.revenuecat.purchases:purchases:11.6.0")

    // JVM unit tests (the contract fixtures); Eclipse Public License 1.0, test only.
    testImplementation("junit:junit:4.13.2")
}
