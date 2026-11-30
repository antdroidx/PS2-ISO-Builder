# Development log

## 2026-11-29 — initial standalone editor

User reported that NCAA NEXT Android 0.3.2's UDF-enabled creator worked, requested
a standalone tool/repository, named it PS2-ISO-Builder, and clarified that it should
edit existing ISO contents with add/remove/replace operations.

Extracted the existing Kotlin ISO9660/UDF creator and NCAA recipe. Added a
standalone JVM/Swing editor with in-memory change plans, direct streaming from
the original ISO, replacement-file references, extraction into unique folders,
new-output-only rebuilding, full hash/namespace verification, cancellation and
owned interrupted-job recovery. Retain original file order where possible, empty
folders and source system area; do not claim fixed-LBA or layer-layout preservation.

Added CLI list/extract/edit/recover/NCAA commands and a Windows portable package
with a JDK21-generated runtime, separate graphical/console launchers, source
provenance, licenses, roadmap, and cached GitHub Actions build/release workflow.

Tests cover payload edits, rename, empty folders, traversal/collision rejection,
changed-source rejection, extraction preservation, cancellation and owned recovery.
Full NCAA profile output matches the Android creator's SHA-256. A full-size generic
edit added QA/NOTE.TXT while retaining all 82 original file payloads; independent
pycdlib validated all 83 UDF/ISO entries. No game image or BIOS is shipped/uploaded.

Packaging verification caught that jpackage removes native Java commands from
its compact runtime; a dedicated console launcher replaces the initial batch
wrapper's java.exe assumption. GUI layout rendering is checked separately from
interactive file-picker flows. Actual results and limitations: TEST_RESULTS.md.

Initial public repository created at antdroidx/PS2-ISO-Builder. Added cross-platform
manifest byte preservation and executable wrapper metadata, then validated the
latest Windows Actions run (46315750330): 22 tests passed/2 optional skipped,
synthetic independent UDF audit passed, portable package and launcher passed.
The earlier superseded run was cancelled. Downloaded and smoke-tested CI binaries,
verified their checksums, and published them as the v0.1.0 prerelease. Record the
run/source and asset hashes in TEST_RESULTS.md. Public source contains only code,
licenses and metadata; no original/mod game payload, BIOS or user saves.

Publishing also triggered tag run 46316092675. It completed before cancellation
could be applied and failed the independent audit: cached Gradle test results did
not restore the undeclared synthetic ISO export. The application build/unit checks
were not the failure. Declared the export as a named test output so cache restores
include it; opted external GUI/full-disc fixtures out of task caching. Made future
release jobs retain existing verified assets. No published assets were replaced.

Cache fix verified locally by deleting the reserved synthetic export and observing
`:test FROM-CACHE` restore it; independent pycdlib audit then passed. Follow-up
Actions run 46316306434 on 3dea93c passed. Cancelled duplicate workflow-dispatch run
46316306644 at the same source. The tested/published application code is unchanged;
this follow-up corrects CI output tracking and release idempotence only.

## 2026-11-29 — Android correction and cross-platform packages (0.2.0)

The user clarified the intended standalone tool was Android, asked to keep Windows,
and then requested macOS/Linux support. Retained Windows; extracted a shared :core
JVM module without Swing, and added an opt-in :android-app with independent package
org.ps2isobuilder.android (versionCode 1/versionName 0.2.0). Direct shared-storage
and SD-volume browsing uses user-granted file access, not large private-storage ISO
copies. Added add/remove/replace/rename/extract/save UI, foreground progress/cancel,
background operation, interrupted-job recovery, rotation state and packaged licenses.
No BIOS, emulator engine, game, or installer payload is bundled.

Android API36 x86_64 emulator: two small tests passed (one optional fixture skipped),
then explicit full-size service editing passed in 164.378s, including cancellation,
background continuation and unchanged source hash. Its 83-file result matched the
host rebuild byte for byte, SHA-256
dcc9de57c4b1576cae889726c099bb33f5c8a37de787f0d83eca433190240002.
Independent pycdlib validated all 83 UDF/ISO payloads. Release UI tested through
actual all-files permission settings, ISO browsing, replacement confirmation and
rebuild completion; independent inspection verified the replacement bytes. Shared
desktop JVM suite passed after the module extraction. No physical-device or SD-card
testing is claimed.

Added Linux x64 and macOS arm64/x64 native runtime archive definitions and CI jobs,
with tar executable permission preservation and extracted-launcher checks. Windows
remains a ZIP. macOS distribution is not notarized. CI packages Android with its
retained encrypted development signer, certificate SHA-256
712290adeb131a53871268da5c661a2437c7df8314342de002ada27fc1a1abac.
Platform CI build/launcher results will be recorded after observed completion.

Observed final matrix 46321134293 on 460a810: all four desktop targets plus Android
passed. Each desktop ran 22 passing tests/2 optional skips, independent UDF audit
and extracted launcher checks. First Mac attempts rejected version 0.2.0's leading
zero; use a positive internal bundle build number and retain public version in a
generated Info.plist template. Verified both downloaded Mac plist versions and tar
executable permissions. Windows/Linux earlier passed and passed again in the final
matrix. Android generated-license source-set provider restriction was corrected.

Final signed Android UI additionally built NEXT 27 from original + official ZIP
while backgrounded; completed image hash matches cf44862c...18b013f. Its debug/editor
test images were removed only after verifying ownership markers to free AVD test
space; original/installer inputs and host originals were retained. Downloaded CI
APK installed as an update with the same signer and retained file access. APK SHA
78d23b26b1a7f095ef6ac360cdaf2081cb3a29c4961593e949abdac2838d73dd.
No physical Android, SD-card, or interactive Mac/Linux test is claimed.


## 2026-11-29 � 0.3.0 version-neutral NCAA NEXT / folder creation

User requested unrestricted NCAA release selection and creating a disc from an
already prepared folder. Both Android and desktop now expose Create from folder;
CLI has `create --folder ... --output ...`. IsoProject supports direct folder
sources, empty directories and the same hash/write/UDF verification/cancellation
path without a temporary source ISO or a large extracted-data copy. Output inside
the prepared source tree is rejected; inputs are retained.

NCAA runtime entrypoints now use NextInstaller instead of the pinned v17.1 recipe.
The adapter detects a single mod/ payload and reads simple del/erase/rd/rmdir
cleanup declarations in mod/install.bat, after applying overlays. No scripts or
helper executables run. Unsupported archive layouts/conditional cleanup direct
the user to the prepared-folder route. Releases have no number/hash whitelist;
this is not an arbitrary batch interpreter or an authenticity check. ZIP contents
stream directly for hashing/writing, removing the old mod staging requirement.
The original pinned builder/manifest remain as regression fixtures only.

Local Gradle tests: 26 passed, 2 optional skipped, no failures. Release/debug and
device-test APKs built. API36 x86_64 AVD instrumentation: three tests passed,
optional full-disc test skipped (runner says OK (4 tests)); the new folder service
case was also run alone and passed. The full 3.817GB v17.1 adapter output has the
same 82 payload hashes and file locations as the previously working creator.
Independent pycdlib audit confirms all UDF/ISO payloads agree. Metadata label and
author now identify the generic builder, so whole-image SHA differs by design.
No physical-device or new game boot acceptance is claimed.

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
