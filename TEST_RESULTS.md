# Initial validation — 0.1.0

See the 0.2.0 Android/cross-platform section below for the expanded application.

Local Windows x64 validation, November 29, 2026.

- JVM suite: 24 tests; the standard run passes 22 and skips two optional fixtures.
  A separate opt-in GUI layout run executes the render fixture, leaving only the
  optional full-disc unit fixture skipped. Functional tests cover the core creator,
  editor operations, empty directories, source preservation, path rejection,
  cancellation, extraction, CLI and interrupted-job recovery.
- Full-size CLI NCAA profile creation passed using the locally supplied original
  game and official NEXT 27 v17.1 ZIP. Output: 3,817,193,472 bytes, SHA-256
  `cf44862cb33b9526d60b43787afabf3af17345fa7a230adf17f8ee0a218b013f`,
  byte-identical to the UDF-enabled Android creator.
- A full-size editor CLI rebuild added `QA/NOTE.TXT`. The resulting ISO had 83
  files and 3,817,203,712 bytes. Independent inventory/hash comparison verified
  all 82 existing file payloads unchanged and only the requested file added.
- Independent pycdlib 1.22.0 decoded all 83 UDF files and compared their sizes and
  SHA-256 values to ISO9660; all matched. The input images were kept intact.
- The Swing content layout is rendered offscreen for visual review. This does
  not represent interactive file-picker/dialog testing.
- The portable runtime and console launcher are smoke-tested without relying on
  a system Java installation. Distribution checksums are supplied separately.

The user reported successful boot with the Android creator before this tool was
extracted. No physical PS2, physical Android device, or generic edited-game boot
test was performed by the development agent. Linux/macOS JAR execution is not
tested yet. Game-specific LBA, disc-check and dual-layer compatibility remains a
limitation, not a passing acceptance result.

Raw local logs, GUI preview and generated test images are excluded from Git under
`artifacts/`. GitHub Actions verifies synthetic fixtures only; it does not receive
user game images or BIOS files. See workflow runs for separate CI results.

## Published CI build

[Windows run 46315750330](https://github.com/antdroidx/PS2-ISO-Builder/actions/runs/46315750330)
passed on source commit `c4ddcccf7d386d6d547ee58895806f27c2893561`: 24 tests,
22 passed/2 optional skipped, independent synthetic UDF audit and packaged native
console version check passed. Downloaded its artifact locally, verified supplied
checksums, and ran its bundled console launcher and batch wrapper against a real
ISO inventory. These CI-produced binaries are the v0.1.0 prerelease assets.

Published SHA-256:

- Windows ZIP: `edee23e0c685aa5a9a3513747af8b59d401a225183fa81481339212855664078`
- Executable JAR: `74a63d19b7f26c40b06bfe7fc82e9153f52f5e2c13f9e7a4ff2caf2c71fc6828`

The earlier run on the initial source commit was cancelled after a subsequent
commit protected the manifest's exact bytes on Windows checkouts. It is not a
passing run. No game image or BIOS was included in either run.
Automatic tag run 46316092675 failed its independent audit because cached tests
did not restore an undeclared synthetic ISO export. It was not cancelled and is
not a passing run. The fixture is now declared as a Gradle test output, ensuring
cache hits restore it. The earlier published application binaries are unchanged.

[Follow-up run 46316306434](https://github.com/antdroidx/PS2-ISO-Builder/actions/runs/46316306434)
passed on `3dea93c` after that cache correction. A local regression also removed
the exported fixture, reran tests with `FROM-CACHE`, and independently decoded the
restored ISO successfully. A duplicate manual run at the same source was cancelled;
it is not counted as a pass. Published v0.1.0 assets retain their verified hashes.

## Android and shared-core validation — 0.2.0

- Desktop unit tests passed after shared-core extraction: 24 total, 22 passed and
  2 optional GUI/full-disc fixtures skipped.
- API36 x86_64 Android emulator: 2 small tests passed, 1 explicit full-disc fixture
  skipped in the normal run. Service edit/save/extract preserved the source and
  unrelated save sentinel, with add/remove/replace/rename and empty folders checked.
- Explicit full-size Android service test passed in 164.378 seconds. It cancelled
  a hash pass, then rebuilt while the Activity was in the background. The source
  SHA-256 was retained and the output contained 83 files.
- Android and desktop output SHA-256 matched:
  `dcc9de57c4b1576cae889726c099bb33f5c8a37de787f0d83eca433190240002`.
  Independent pycdlib validated all 83 files through both filesystems.
- Signed release UI: navigated the actual Android file-access settings and browser,
  opened a synthetic ISO, replaced DATA/KEEP.DAT and saved a new ISO. Independent
  parsing verified its UDF/ISO payloads and exact replacement bytes.
- Android app uses its own package, no emulator/BIOS, and direct shared/SD storage.
  Physical-device, real SD-card and older-Android acceptance are still open. These
  are emulator tests, not physical-device tests. Desktop interactive macOS/Linux
  acceptance is distinct from their CI compilation/CLI launcher checks.

### Observed 0.2.0 release checks

[CI run 46321134293](https://github.com/antdroidx/PS2-ISO-Builder/actions/runs/46321134293)
passed on code commit `460a810`: Android APK signing/package checks and all four
desktop targets (Windows x64, Linux x64, macOS arm64, macOS x64) passed. Each
desktop executed 24 unit tests (22 passed/2 optional skipped), an independent UDF
audit, and its extracted native launcher's CLI check. Linux/macOS launcher checks
also read the synthetic ISO. Interactive Mac/Linux GUI behavior is not claimed.

Downloaded all six CI application assets. Verified Unix executable permissions,
Mac public version 0.2.0, and Android signature/alignment; installed the CI APK over
the local release and confirmed file permission retention. APK SHA-256:
`78d23b26b1a7f095ef6ac360cdaf2081cb3a29c4961593e949abdac2838d73dd`.
The Android signing certificate is
`712290adeb131a53871268da5c661a2437c7df8314342de002ada27fc1a1abac`.

The final signed Android UI also created a full NCAA NEXT image from the supplied
original and official ZIP while in the background. Completion/state and whole-file
SHA-256 were checked: `cf44862cb33b9526d60b43787afabf3af17345fa7a230adf17f8ee0a218b013f`,
identical to the previously working creator. This is creation verification, not
gameplay testing by this file-editing application.

The preceding matrix failed on macOS because jpackage rejects a zero leading
bundle build number. Packaging now uses a positive internal Mac build counter
(1.2.0) while its Info.plist and UI retain public version 0.2.0. Both architectures
passed after correction. An earlier source-set provider configuration error was
also corrected before the successful release build. Failed/cancelled runs are not
counted as successful validation. See the release's checksums for every asset.


## 0.3.0 � local validation (2026-11-29)

- Host: 26 tests passed, 2 opt-in tests skipped; zero failures/errors.
- Added folder build/CLI round trip with edited payloads and empty directories,
  source preservation, output-inside-source rejection, missing boot executable,
  cancellation cleanup, two differently named/versioned installer payloads, and
  rejection of unsafe/conditional cleanup declarations.
- Android release/debug/instrumentation APKs built successfully. API36 x86_64
  emulator instrumentation: 3 passed + 1 optional full-disc skip. Folder-service
  test also passed separately. No physical Android or SD-card acceptance.
- Full original + v17.1 installer through the new version-neutral path: 82 files,
  3,817,193,472-byte ISO; zero added/removed/changed/relocated payloads versus the
  known working creator fixture. Independent pycdlib read/hashed both namespaces:
  82 ISO files, 82 UDF files, all payloads match. Labels/authorship are generic now.
- Compatibility is based on supported installer structure, not version number.
  Arbitrary future installer scripts/layouts are not claimed; prepared folders
  provide the version-independent path. No new physical/gameplay test performed.

Signed Android release UI: selected a prepared synthetic game folder through the
file browser, reviewed its files and saved a new ISO. Completion path was pulled
and independently checked with pycdlib: both ISO/UDF files match. This UI test uses
a synthetic executable fixture and does not constitute a game boot test.

Full prepared-folder regression also passed: extracted the known working NCAA
NEXT disc into a local source folder, built it with `create --folder`, and compared
all 82 file hashes against the reference (zero payload changes). Independent
pycdlib verified all 82 UDF/ISO payloads. The resulting image is 3,817,193,472 bytes.
Folder creation uses fresh ordering/mastering metadata; game boot was not tested.
Final APK signer matches the retained certificate 712290ad...1a1abac.

Final v0.3.0 CI run 46335459870 (source 5714580): Android plus Windows x64, Linux
x64, macOS Apple Silicon and Intel build/test/package jobs all passed. Desktop
jobs include independent UDF and extracted native launcher checks. Android CI
compiles the device-test APK; actual emulator execution was performed locally.
CI APK SHA-256: bfbb118a01461c9664d2522951dcfaca77b1bbfd05656654b2a44a44226e03d8.
Downloaded CI APK installed and launched on the owned AVD. The duplicate main-branch
workflow was cancelled intentionally; the tag workflow provides final evidence.


## 0.3.1 - desktop heading correction

User screenshot revealed that the desktop NCAA tab heading still displayed
NCAA NEXT 27 v17.1 in the published 0.3.0 JAR. An earlier exact-string replacement
missed that heading; other labels and the runtime installer adapter were updated.
Corrected heading to generic NCAA NEXT. No ISO engine or installer behavior changed.

Verified the rebuilt 0.3.1 JAR and the JAR inside the downloaded Windows CI ZIP:
the generic NCAA heading is present and the old v17.1 heading is absent.
This correction does not change the ISO engine or installer interpretation.


## 0.4.0 - declarative patch-only ZIPs (2026-11-29)

Implemented UTF-8 install.txt format 1: explicit replace/add/remove operations,
optional source-file and payload SHA-256 checks, descriptive patch name/version.
No ImgBurn or script execution is required. Manifest paths, duplicate/overlapping
targets, missing payloads, wrong operation types, unsupported formats and broken
BOOT2 layouts are rejected. Legacy mod/install.bat packages remain supported.
Android, Swing and CLI share the same parser and plan. UI flows show every actual
change before building and bind approval to source/archive identity and plan/ZIP
metadata; edits require re-review. CLI supports review and optional --approval.
ZIPs stream directly; source hashes run before modifications, payload hashes are
enforced before writing any output, and all output data is read back for hashing.
The publisher guide/example are included in desktop packages and Android About.

Local validation: 37 host tests passed, 2 optional tests skipped, zero failures.
Release/debug/test APKs built; API36 x86_64 emulator instrumentation: 4 passed,
1 opt-in full-disc test skipped (runner reports OK (5 tests)). New Android test
covers manifest review, approved build, all three operation types and unchanged
source bytes. Full local fixture packages only the 19 v17.1 mod payloads plus
install.txt with 31 removal directives and optional hashes, with no ImgBurn or
scripts. Its 352 expanded changes exactly match the legacy installer plan.
The resulting 3,817,193,472-byte image preserves all 82 reference payload hashes
and LBAs (zero added/removed/changed/relocated files). Independent pycdlib confirms
all 82 UDF/ISO payloads agree. Patch fixture/game data stays in ignored artifacts;
no game payloads, ISOs, BIOS or private signing key are committed or uploaded.
This verifies creation, not game boot. No physical-device or SD-card test claimed.

Signed release Android UI validation also passed: selected the synthetic source
and patch ZIP, displayed all three operations, cancelled review, reopened review,
approved the plan and produced an ISO. Independent pycdlib verified its 3 ISO/UDF
payloads; the source ISO hash still matches the host fixture. No gameplay claimed.

Final v0.4.0 CI run 46338893457 on source 36af204 passed all Android/Windows/Linux/
macOS ARM64/Intel build jobs and release publication. Desktop jobs ran the host
suite and independent filesystem/extracted launcher checks. The duplicate main
workflow was intentionally cancelled. Downloaded Windows ZIP includes the authoring
guide/example; CI APK includes both as offline assets and installed as an update
on the owned AVD. CI APK SHA-256:
d2a0d37e94db7b9647159fca34be064845685f7d2d6ba638c79c19f6112eb86d.
Final local APK About menu opened the bundled guide and example successfully.


## NEXT27 v17.2 release-specific manifest example

Added examples/NEXT27-v17.2/install.txt and packaging instructions, using START.BAT
as requested for cleanup. Read the official v17.2 installer, verified its archive
SHA-256 against GitHub's published asset digest (73e1fc32...c33f9d24), and expanded
its QKL/CAFE wildcards against the original USA game inventory. Manifest declares
19 replacements, 4 folder removals and 27 file removals, with two original-game
file hashes and every payload SHA-256. It uses the existing mod/ layout; helper
scripts and the three deleted empty QKL placeholders are not included as payloads.
This is a full install from original NCAA Football 06 USA, not a patched-ISO updater.

Validated with the existing 0.4.0 parser/CLI. All 352 expanded changes match the
legacy v17.2 installer plan. A local-only patch ZIP containing the new manifest and
19 payloads built successfully with approval and hash enforcement. Result is
3,820,001,280 bytes with 82 files; every payload and LBA matches the existing v17.2
reference image (zero added/removed/changed/relocated files). Independent pycdlib
confirmed all 82 UDF/ISO payloads agree. No device/game boot test was performed.
Only manifest/hash metadata and documentation are published; no patch/game payload,
ISO, BIOS or installer helper is committed. No app code or app release is changed.
