// RoadPrint for Android (docs/designs/android-app-0.1.md). The Phase 0 spike in android/spike is a
// separate build and is not included here.
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "roadprint-android"
include(":app")
