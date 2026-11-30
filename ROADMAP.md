# Roadmap

## 0.1 — standalone desktop editor

- [x] Reuse working ISO9660/UDF creator without an emulator dependency.
- [x] Open/list ISO contents, retain empty folders and original file order where possible.
- [x] Extract, add files/folders, replace, remove and rename paths.
- [x] Rebuild a separate image; shared UDF/ISO extents and full output verification.
- [x] Progress/cancel, interrupted-build cleanup and source preservation.
- [x] Optional verified NCAA NEXT 27 v17.1 creation profile.
- [x] Command-line equivalents and portable Windows packaging with runtime.
- [ ] Broader game/device boot acceptance beyond the NCAA NEXT creator report.

## 0.2 — Android and cross-platform distribution

- [x] Independent Android app using shared core, direct shared/SD storage and foreground jobs.
- [x] macOS Intel/Apple Silicon and Linux x64 runtime package/build definitions.
- [x] CI unit tests, independent UDF audit and extracted native launcher checks on each desktop platform.
- [ ] Physical Android/SD-card acceptance and interactive macOS/Linux desktop acceptance.

## 0.3 � version-neutral NCAA NEXT and prepared folders

- [x] Remove fixed release/hash restrictions from user-facing NCAA creation.
- [x] Read installer payloads and supported cleanup declarations directly from ZIP.
- [x] Build prepared game folders on Android, Windows, macOS, Linux and CLI.
- [x] Preserve source files, empty folders, output verification and cancellation.
- [ ] Additional archive-layout adapters as official installer formats evolve.

## 0.4 - patch-only ZIP manifests

- [x] Versioned install.txt format for explicit replacement/addition/removal plans.
- [x] Optional base-game and payload SHA-256 validation.
- [x] Full patch review in Android, desktop and CLI; builds bound to reviewed plans.
- [x] Legacy installer compatibility and direct ZIP streaming; no ImgBurn required.
- [x] Publisher guide and example install.txt.

## Later

- [ ] Saved edit projects and comparison/export of change manifests.
- [ ] Tree navigation, drag/drop and richer file inspection.
- [ ] Evaluate fixed-LBA/in-place-size-preserving replacement as a distinct mode.
- [ ] Preserve or explicitly reconstruct additional mastering metadata and layer layouts.
- [ ] Broader ISO naming/layout coverage based on real fixtures.
- [ ] Desktop code signing/notarization and broader platform/device testing.
- [ ] Additional declarative installer formats with previewable file-change plans.
