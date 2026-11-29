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
