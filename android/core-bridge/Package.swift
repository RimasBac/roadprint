// swift-tools-version:6.0
// Android Phase 0 spike bridge (docs/designs/android-phase0-spike.md). Deleted after the board's
// decision; Phase 1 creates RoadPrintCoreAndroid from scratch.
import PackageDescription

let package = Package(
    name: "RoadPrintCoreBridge",
    // Matches RoadPrintCore's minimum so SwiftPM resolves the dependency on a Mac.
    platforms: [.macOS(.v15)],
    products: [
        .library(name: "RoadPrintBridge", type: .dynamic, targets: ["RoadPrintBridge"]),
    ],
    dependencies: [
        .package(path: "../../RoadPrintCore"),
    ],
    targets: [
        .target(name: "SpikeFacade", dependencies: [.product(name: "RoadPrintCore", package: "RoadPrintCore")]),
        .systemLibrary(name: "CJNI", path: "Sources/CJNI"),
        .target(name: "RoadPrintBridge", dependencies: ["SpikeFacade", "CJNI"]),
    ],
    swiftLanguageModes: [.v6]
)
