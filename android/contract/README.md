# Android ↔ core contract

`fixtures/` holds what the core facade (`android/core-android`) returns for every operation the Android app reads,
on fixed inputs (docs/adr/0009-shared-feature-architecture.md §3.1). IDs are replaced by `<id-N>`.

- `ContractFixtureTests.swift` (Linux, `android-core-facade`) fails when an output changes.
- The Android app's JVM unit tests (`ContractFixturesTest`, `android-app` job `unit`) decode the same files strictly
  into its Kotlin types (`android/app/.../core/contract`, named after the Swift types), encode them back and compare,
  so a field added, renamed, retyped or removed in a core display type fails until the Kotlin side agrees. The test
  names each fixture's class; `operations.txt` must list exactly those fixtures.

To accept a change: the `android-core-facade` run uploads the produced files as the `contract-fixtures` artifact
(or run `swift test` with `CONTRACT_OUTPUT_DIR=<dir>`). Review the diff, copy them here, and update the Kotlin types.
