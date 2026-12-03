## What and why

<!-- ROA-… and one or two sentences. -->

## Both apps (docs/adr/0009-shared-feature-architecture.md)

Every feature ships on iPhone and Android. Tick what applies, or say why not.

- [ ] Rules and screen state live in `RoadPrintCore` (a display type with tests), not in a view.
- [ ] iOS change, with macOS CI linked.
- [ ] Android change: `android-app` green, screenshots checked.
- [ ] Facade (`android/core-android`) updated, with its Linux test.
- [ ] Strings added to the iOS String Catalog and to Android (Android wording: "phone", not "iPhone").
- [ ] Design values come from `Design/tokens.json` or card tokens, not literals.
- [ ] Twins: if `Tools/ci/twins.json` lists a file you changed, its twin changed too, or this body has a line `twin-ok: <reason>`.
- [ ] `docs/design/SCREENS.md` and `docs/android/PARITY_SPEC.md` updated if a screen changed.

## Verification

<!-- CI runs, screenshots, what was not checked. -->
