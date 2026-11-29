# PS2 ISO Builder

A standalone desktop tool for browsing and rebuilding PlayStation 2 DVD images.
Open an existing ISO, extract files for editing, add files/folders, remove or
replace entries, rename paths, then save a **new** ISO. The original image stays
unchanged. No emulator or PS2 BIOS is needed.

The optional **Create NCAA NEXT 27** profile creates NEXT 27 v17.1 from your
original USA NCAA Football 06 ISO and the official installer ZIP.

## Windows download

Download the Windows x64 ZIP from [Releases](https://github.com/antdroidx/PS2-ISO-Builder/releases),
extract the entire folder, and run `PS2-ISO-Builder.exe`. The portable application
includes a Java runtime. Keep its `app` and `runtime` folders alongside the EXE.
There is no installer and no separate Java installation is needed.

The executable JAR is also available for Windows, Linux and macOS with Java 21+.
Only Windows is packaged with a runtime in this initial release.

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

## NCAA NEXT profile

Choose the original NCAA Football 06 USA ISO, the official
`1-NEXT27-V17.1-ISO-INSTALLER.zip`, and an output folder with about 6.5 GiB free.
The tool validates pinned original-game and installer metadata, stages only the
required mod files, creates an ISO9660/UDF bridge, and checks every output file.
Use the profile's download button to obtain the official installer yourself.
The installer, game, BIOS and textures are not bundled or downloaded automatically.

This uses the creator that shipped in NCAA NEXT Android 0.3.2. The Android user
reported successful boot after that UDF correction; this is user-reported
validation, not physical-device testing performed by this project's agent.

## Command line

In the portable folder use `PS2-ISO-Builder-CLI.bat`. With Java 21+ use:

```text
java -jar PS2-ISO-Builder-0.1.0.jar --help
java -jar PS2-ISO-Builder-0.1.0.jar list --iso game.iso
java -jar PS2-ISO-Builder-0.1.0.jar extract --iso game.iso --path DATA --output work
java -jar PS2-ISO-Builder-0.1.0.jar edit --iso game.iso --output output --replace DATA/FILE.DAT=edited.dat --add EXTRA/NOTE.TXT=note.txt --remove DATA/UNUSED.DAT
java -jar PS2-ISO-Builder-0.1.0.jar ncaa --original original.iso --installer official.zip --output output
java -jar PS2-ISO-Builder-0.1.0.jar recover --output output
```

Quote arguments containing spaces. Output folders must already exist. Editing
operations apply in the order supplied. Exit codes: 0 success, 1 error, 130 cancelled.
The generic editor does not validate an arbitrary game's expected file hashes;
it verifies that its output matches your edit plan.

## Development

```text
gradlew.bat test fatJar
gradlew.bat portableZip
```

Gradle uses JDK 21 via toolchains and caches dependencies/compilation. If rebuilding
an existing portable app image after source changes, run `gradlew.bat clean` first.
Build outputs are under `build/`. GitHub Actions builds and tests the Windows ZIP
and executable JAR on pushes/manual runs; version tags publish a prerelease.
Only explicit application outputs and test reports are uploaded, never disc images.

See [development log](DEVELOPMENT_LOG.md), [roadmap](ROADMAP.md),
[test results](TEST_RESULTS.md) and [source provenance](PROVENANCE.md).

GPL-3.0-or-later. See [LICENSE](LICENSE) and [third-party notices](THIRD_PARTY_NOTICES.md).
