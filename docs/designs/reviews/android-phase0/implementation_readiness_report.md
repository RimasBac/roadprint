# Stage 9: Implementation Readiness Test

**Target:** `docs/designs/android-phase0-spike.md` revision 2, DetailedRange (lines 156–359)

## Reviewer Status

| Reviewer | Standard | Status |
| --- | --- | --- |
| `egm-implementation-readiness` | implementation-readiness-standard | completed |
| `egm-codebase-details` | implementation-readiness-standard | completed |
| `egm-style` | persona rules | completed |

**Verdict: not ready as written.** The core-API references in PR 2 check out against the code. Five steps wouldn't work as written, and several leave decisions to the implementer.

## Blockers

| # | Finding | Lens | Items |
|---|---|---|---|
| R1 | ICU can't be named or subtracted: `--static-swift-stdlib` links Foundation and ICU into `libRoadPrintBridge.so`, so no `NEEDED` entry holds "icu" | readiness B1, codebase M4 | 22, 24, 26, criterion 4 |
| R2 | Size is measured on unstripped libraries; stripping depends on whether AGP finds an NDK | readiness B2 | 17, 22, 26 |
| R3 | `libs-<abi>.txt` path differs between item 22 (`out/jniLibs/…`) and item 26 (`out/…`); it would also be copied into jniLibs | readiness B3 | 22, 26 |
| R4 | No feasible machine to generate the goldens, and the architecture is unspecified (aarch64 server vs x86_64 `core-tests`) | readiness B4, codebase M5 | 9 |
| R5 | The phone test script runs only XCTest (Swift Testing needs a second run with `--testing-library swift-testing`); the glob is ambiguous; MSYS rewrites device paths; the execute bit is lost; runtime libraries aren't collected | readiness B5, codebase M1–M3 | 25, 26 step 5 |
| R6 | The claim "not triggered by PR 1 or PR 3" is false: `core-tests` has no path filter, and its `static-checks` job always runs. `core-evidence` runs after PR 2 merges | codebase B1, style M1 | NFR, Verification |

## Major

| # | Finding | Lens | Items |
|---|---|---|---|
| R7 | The skip action's interface (inputs, outputs `swift-install`/`swift-sdk`, `jni.h` in the sysroot) is assumed, with no fallback; the `--swift-sdk`/`--triple` form isn't explained | readiness M1, codebase N6 | 26 |
| R8 | `ANDROID_NDK_HOME` stays on the runner's default NDK after installing NDK 30 | readiness M2, codebase M6 | 26 |
| R9 | `summarize.py` rules are underspecified (CSV column, MB unit, asset subtraction, `libs` format) and untested | readiness M3, codebase M4 | 24 |
| R10 | Bridge types (`Indexes`, `BrennerJob`, `SpikeError`) and JNI signatures are undefined; `processGPX` steps are by reference only; the error return after `ThrowNew` isn't given | readiness M4, codebase N4, style M7 | 12, 13 |
| R11 | Criterion 2 can go unmeasured on Android if bundled resources don't load; there's no app-side check against the committed golden | readiness M5, codebase N7 | 6–8, 20 |
| R12 | The search-dir rule for libraries is vague | readiness M6 | 26 |
| R13 | The locale test can't fail for the reason it gives, and doesn't detect missing ICU | codebase M7, style M4 | 8 |
| R14 | Is a red `core-on-android` acceptable for PR 3? Verification and item 26 disagree | style M2 | 26, Verification |
| R15 | Item 27 belongs to no PR; NDK "pinned" is floating | style M5, M6 | 27, pins |

## Nits

- Thumbnail maths: three floor-means per cell, alpha ignored, `count == rows*cols*3`; add a small unit test.
- `compareBytes`: specify the lookup (`withExtension: nil`), `Fixtures.Missing(name:)`, imports, a `sourceLocation` parameter, and the message when one buffer is a prefix of the other.
- Redundant `updatedAt` assignment: keep it with a comment.
- `AreaNamer` is only load-timed; say so.
- The job name is inconsistent (`core-linux-6.4.3` vs `core-linux-643`).
- `concurrency` mapping syntax; the `yes |` pipefail issue; explain why the trigger paths are narrow.
- Wording: the §8 lines, "leave with the spike", which table is meant, `timeout-minutes`, defining `sdkInt`/`tripJsonBytes`, the redundant `.gitignore` entry, the circular wording in item 27, the 7,000-line source, the `platforms` reason, and why `summarize.py` doesn't fail on criteria.
- The 12-minute `core-tests` timeout with a third debug terrain render: record the time.
