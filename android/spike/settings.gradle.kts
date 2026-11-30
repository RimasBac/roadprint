// Android Phase 0 spike: a throw-away measurement app (docs/designs/android-phase0-spike.md).
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "roadprint-spike"
include(":app")
