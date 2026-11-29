# Initial validation — 0.1.0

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
