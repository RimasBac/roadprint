# Goldfish review of the Android app 0.1 design

The review ran on 2026-11-30 with two fresh-context reviewers. The resolutions are in the design doc's "Revision 2" section.

- **Zoom-out** (`egm-zoom-out`, zoom-out standard): 0 blockers, 6 major, 7 nits. The main points:
  - display logic belongs in the core (rule 9);
  - reuse `TripImporter`;
  - the service must own End, because of a race;
  - the session start on resume;
  - spike scripts were due for deletion;
  - buffering behind `TripStore.flush`;
  - auto-ending forgotten trips;
  - CI triggers.
- **Codebase details** (`egm-codebase-details`, implementation-readiness standard): 5 blockers, 15 major, 7 nits. The blockers:
  - the JNI target wouldn't build on Linux;
  - a product-name clash;
  - the test session start;
  - the End race;
  - the altitude artifact.

  The majors covered Swift 6 concurrency, lifecycle and permissions, Gradle, tokens, CI and the display contract.

Both reports were delivered in the session transcript. Every finding was accepted, except two. The JSON key lists were replaced by core types rather than fixed. The append cost was accepted for 0.1, to be measured on the phone.
