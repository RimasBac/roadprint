// swift-tools-version:6.0
// The shared core for the Android app (docs/designs/android-app-0.1.md). Builds libRoadPrintCoreJNI.so.
// On Linux (swift test) the JNI target compiles to nothing: <jni.h> exists only in the Android SDK.
import PackageDescription

let package = Package(
    name: "RoadPrintCoreAndroid",
    // Matches RoadPrintCore's minimum so SwiftPM resolves the dependency on a Mac.
    platforms: [.macOS(.v15)],
    products: [
        // libRoadPrintCoreJNI.so. ("RoadPrintCore" would clash with the core package's product.)
        .library(name: "RoadPrintCoreJNI", type: .dynamic, targets: ["RoadPrintCoreJNI"]),
    ],
    dependencies: [
        .package(path: "../../RoadPrintCore"),
    ],
    targets: [
        .target(name: "AndroidCore", dependencies: [.product(name: "RoadPrintCore", package: "RoadPrintCore")]),
        .systemLibrary(name: "CJNI", path: "Sources/CJNI"),
        .target(name: "RoadPrintCoreJNI", dependencies: ["AndroidCore", "CJNI", .product(name: "RoadPrintCore", package: "RoadPrintCore")]),
        .testTarget(name: "AndroidCoreTests", dependencies: ["AndroidCore"]),
    ],
    swiftLanguageModes: [.v6]
)
