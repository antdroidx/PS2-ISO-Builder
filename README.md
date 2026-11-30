# PS2 ISO Builder

A standalone Android and desktop tool for browsing and rebuilding PlayStation 2 DVD images.
Open an existing ISO, extract files for editing, add files/folders, remove or
replace entries, rename paths, then save a **new** ISO. The original image stays
unchanged. No emulator or PS2 BIOS is needed.

Choose **Create from folder** to build a ready-to-go game folder without an input ISO.
The **Create NCAA NEXT** workflow accepts installer releases by their contents,
without pinning a release number or requiring one exact archive hash.

## Downloads

Download platform packages from [Releases](https://github.com/antdroidx/PS2-ISO-Builder/releases).

| Platform | Package | Launch |
|---|---|---|
| Android 8+ | `PS2-ISO-Builder-0.4.0-Android.apk` | Install the independent `org.ps2isobuilder.android` app. |
| Windows x64 | `windows-x64.zip` | Extract the entire folder; run `PS2-ISO-Builder.exe`. |
| Linux x64 | `linux-x64.tar.gz` | Extract; run `./ps2-iso-builder` from its top folder. |
| macOS 11+ Apple Silicon | `macos-arm64.tar.gz` | Extract; open the bundled `.app`. |
| macOS 11+ Intel | `macos-x64.tar.gz` | Extract; open the bundled `.app`. |
| Java 21+ | Executable `.jar` | `java -jar PS2-ISO-Builder-0.4.0.jar` |

Desktop packages include their own Java runtime. Keep each package's application
and runtime files together. macOS packages are not notarized; approval is controlled
by macOS. The original Windows 0.1.0 release is retained.

## Android storage and background operations

Grant the requested file access, then use the built-in browser for internal shared
storage or an external SD card where Android permits direct read/write access.
Game data does not need to be under `Android/data`; large ISO files are not copied
into private app storage. Cloud-only/document-provider sources are not supported
by this initial direct-file browser. File access can be revoked in Android settings.

Editing actions mirror the desktop editor: open, filter, select entries, extract,
add files/folders, replace, remove, rename, and save a rebuilt copy. Output paths
can be copied from the completion dialog. The NCAA NEXT creation tab is separate.
Build/extract operations use a foreground service with progress and cancellation,
so they can continue while the screen is closed or the app is in the background.
After process interruption, choose **Recover** for the output folder before retrying.
Edit plans are in memory; they do not survive process termination yet.

## Edit an ISO

1. Choose **Open ISO** in the editor tab. The table shows full disc paths, folders,
   sizes and pending changes. Filter paths to find entries.
2. Use **Extract selected** to copy selected files/folders into a new, unique
   subfolder. Edit those copies with your preferred editor.
3. Select a file and choose **Replace file**, or use **Add file**, **Add folder**,
   **Remove** and **Rename** to change the in-memory plan.
4. Choose **Save rebuilt ISO**, select an output directory, and review the rebuild
   warning. The tool hashes input files, writes shared ISO9660/UDF extents, and
   verifies the rebuilt payloads before renaming the partial image to `.iso`.

Changes are held in memory until rebuilding; there is no saved-project format yet.
Replacement files remain where you selected them. The tool creates an exclusive
`PS2-ISO-build-<UUID>` output folder and never overwrites the original ISO, saves,
or another completed image. Extraction also uses a new folder to prevent overwrites.

## Supported images and limits

This is a **DVD ISO9660/UDF rebuilder**, not a universal PS2 disc patcher. Rebuilding
changes file positions (LBAs). Games that use hard-coded LBAs, custom disc layouts,
disc checks or layer-specific data can require game-specific tools or patches.
It does not preserve dual-layer boundaries, unknown mastering metadata or every
UDF extension. Test your rebuilt image in its intended environment.

Input must be a seekable 2048-byte-sector `.iso` with conventional ISO9660 names.
Raw CD BIN/CUE, compressed images, UDF-only images, multi-extent files and special
interleaved layouts are rejected. The current limits are 10,000 files, 1,023
subdirectories, 8 folder levels and 4 GiB minus one byte per file. Added paths use
uppercase ASCII letters/numbers/underscores/dots, at most 31 characters per component.
Case collisions and unsupported names are rejected. Empty folders are retained.
The rebuilt layout must contain `SYSTEM.CNF` and its PS2 `BOOT2` executable.

Allow space for a complete new ISO plus about 512 MiB safety margin. The editor
streams unchanged data directly from the source ISO and replacements from their
selected files; it does not extract the entire source first. Cancellation removes
the unfinished output image. **Recover interrupted build** discards only marked,
incomplete tool-owned output; completed ISOs and source files are retained.

## Create from a prepared folder

Choose **Create from folder** in the ISO editor, then select the game folder whose
root contains `SYSTEM.CNF` and its `BOOT2` executable. Review the file list, optionally
edit the plan, then choose **Save rebuilt ISO**. This works for any prepared NCAA
NEXT version or another supported PS2 DVD game layout. No original ISO or installer
is needed. Choose an output folder outside the source tree. Files stream directly
from the selected folder; empty directories are preserved. The original folder is
never changed and the new ISO receives the same full payload/UDF verification.

## NCAA NEXT creation

Select your source ISO, a **patch-only ZIP with `install.txt`**, and an output
folder. The builder shows the complete change plan before creating a new ISO.
A patch package needs only the changed/new files and a manifest listing replacements,
additions and removals. **ImgBurn is not needed.** Version text is descriptive;
future releases using the same format do not require an app update.

See the [patch format and publishing guide](docs/PATCH_FORMAT.md) and
[example install.txt](examples/install.txt), plus a complete
[NEXT27 v17.2 example](examples/NEXT27-v17.2/README.md). Optional SHA-256 sections can identify
the expected base game and verify patch payloads. Manifests are declarative data;
no script or program in a ZIP runs. Source ISOs and existing files are retained.

Legacy NCAA Football 06 USA installer ZIPs using `mod/SLUS_212.14` and supported
`mod/install.bat` cleanup declarations remain supported, without a v17.1 whitelist.
For other installer layouts, use a prepared game folder. The ZIP is read directly,
without a large staging copy; allow a complete output ISO plus the safety margin.
The installer, game, BIOS and textures are not bundled or downloaded automatically.
The old pinned v17.1 recipe remains a regression fixture only.

The shared ISO9660/UDF writer derives from NCAA NEXT Android 0.3.2, whose UDF fix
the user reported booting successfully. This is user-reported validation, not
physical-device testing performed by this project's agent.

## Command line

In the portable folder use `PS2-ISO-Builder-CLI.bat`. With Java 21+ use:

```text
java -jar PS2-ISO-Builder-0.4.0.jar --help
java -jar PS2-ISO-Builder-0.4.0.jar list --iso game.iso
java -jar PS2-ISO-Builder-0.4.0.jar extract --iso game.iso --path DATA --output work
java -jar PS2-ISO-Builder-0.4.0.jar edit --iso game.iso --output output --replace DATA/FILE.DAT=edited.dat --add EXTRA/NOTE.TXT=note.txt --remove DATA/UNUSED.DAT
java -jar PS2-ISO-Builder-0.4.0.jar create --folder prepared-game --output output --label PS2_DISC
java -jar PS2-ISO-Builder-0.4.0.jar review --original original.iso --installer patch.zip
java -jar PS2-ISO-Builder-0.4.0.jar ncaa --original original.iso --installer official.zip --output output
java -jar PS2-ISO-Builder-0.4.0.jar recover --output output
```

Quote arguments containing spaces. Output folders must already exist. Editing
operations apply in the order supplied. Exit codes: 0 success, 1 error, 130 cancelled.
The generic editor does not validate an arbitrary game's expected file hashes;
it verifies that its output matches your edit plan.

## Development

```text
gradlew.bat test fatJar
gradlew.bat portableArchive
```

Gradle uses JDK 21 via toolchains and caches dependencies/compilation. If rebuilding
an existing portable app image after source changes, run `gradlew.bat clean` first.
Build outputs are under `build/`. GitHub Actions builds the Android APK, executable
JAR and desktop archives on pushes/manual runs; version tags publish a prerelease.
Desktop jobs run unit tests and independent filesystem/launcher checks. Android
device tests are run locally; compiling their APK in CI is not a device-test pass.
Only explicit application outputs and test reports are uploaded, never disc images.

See [development log](DEVELOPMENT_LOG.md), [roadmap](ROADMAP.md),
[test results](TEST_RESULTS.md) and [source provenance](PROVENANCE.md).

GPL-3.0-or-later. See [LICENSE](LICENSE) and [third-party notices](THIRD_PARTY_NOTICES.md).

### Android development

The shared `:core` module contains the ISO engine without Swing or Android UI.
The desktop project and optional `:android-app` module depend on it. Android is
opted into the Gradle build so desktop-only builds need no Android SDK:

```text
gradlew.bat -PincludeAndroid=true :android-app:assembleDebug :android-app:assembleDebugAndroidTest
```

Set `ANDROID_HOME` to an SDK with platform 36/build-tools 36.0.0. Signed release
builds use `PS2_ISO_KEYSTORE` (or the local development keystore path configured in
the Android module); repository CI restores its retained development key from
`PS2_ISO_BUILDER_DEVELOPMENT_KEYSTORE_BASE64`. No key is committed. The app uses
its own signing identity and package, independent of NCAA NEXT Android.
