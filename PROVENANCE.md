# Source provenance

Initial creator source: `antdroidx/NCAA-NEXT-ANDROID@ae821cb`, from its frontend
directory, independently maintained here. The original ARMSX2 repository is not
changed or required at runtime.

- `NextIso9660.kt`: retained reader/writer, with original directory and volume
  metadata exposed for editing, preserved empty directories, and optional volume
  label/author parameters. Default NCAA output remains byte-compatible.
- `NextUdfBridge.kt`: retained shared-extent UDF bridge with configurable label/author.
- `NextIsoBuilder.kt`: retained pinned NCAA recipe and creator; references to the
  texture installer's path helper were renamed to the extracted `NextIsoFiles`.
- `NextIsoFiles.kt`: ISO-only version of the source installer's containment and
  symlink checks plus the same safety margin.
- `next-iso-v17.1.tsv`: identical hash/size/path metadata, no game file contents.
- `NextIsoBuilderTest.kt`: retained regression tests; optional full-fixture paths
  use independent environment variables instead of the Android checkout location.

The desktop editor, Swing interface, CLI, packaging and GitHub workflow are new.
The UDF layout was originally cross-checked against the public mkps2iso reference;
no authoring-tool binary is bundled.
