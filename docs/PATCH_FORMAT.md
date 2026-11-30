# Patch-only ZIP format (version 1)

PS2 ISO Builder 0.4.0+ accepts a ZIP containing `install.txt` and only the patch
payload files it references. **ImgBurn, batch scripts, PowerShell, an emulator and
a BIOS are not required.** A user selects their own source ISO. The builder reviews
the declared changes and writes a new ISO9660/UDF image without changing that source.

For a release-specific example, see [NEXT27 v17.2](../examples/NEXT27-v17.2/README.md),
derived from its official START.BAT and actual payload hashes.

## Author a patch

Start with [the example manifest](../examples/install.txt), edit the paths to match
your patch and arrange the ZIP like this:

```text
install.txt
files/
  SLUS_212.14
  DATA/
    UNIFORM.DAT
    NEWFILE.DAT
```

Paths on the right are relative to `install.txt`.
One wrapper folder around the entire package is supported. Include exactly one
file named `install.txt` (case-insensitive detection). Referenced payload names are
case-sensitive; forward slashes are required for ZIP paths. No installer executable
or other authoring tool belongs in the package. No program in a ZIP is executed.

`install.txt` uses UTF-8, with optional BOM and Windows or Unix line endings. Blank
lines and full-line comments starting with `#` or `;` are ignored. Sections and
metadata keys are case-insensitive. Duplicate sections/keys and unknown sections
are errors, so a typo cannot silently skip an operation. There is no inline-comment,
variable, command, wildcard, binary-diff or executable-script syntax.

```ini
[patch]
format=1
name=NCAA NEXT
version=YOUR_RELEASE

[replace]
SLUS_212.14=files/SLUS_212.14
DATA/UNIFORM.DAT=files/UNIFORM.DAT

[add]
DATA/NEWFILE.DAT=files/NEWFILE.DAT

[remove]
DATA/OLD.DAT
ONLINE/
```

- `[patch]`: `name` is required; `format` defaults to `1` and rejects other values.
  `version` is optional display text with no application version whitelist. Names
  are limited to 120 characters and versions to 80.
- `[replace]`: the left-hand file must already exist in the source ISO. The right
  side must name a regular file in the ZIP. Complete replacement files are used;
  no assumption about the source ISO's exact sector layout is needed.
- `[add]`: the left-hand destination must not already exist. Parent directories
  are created automatically; the right side names a ZIP payload.
- `[remove]`: one existing ISO path per line. A folder must end in `/` and removes
  its complete subtree. A file path must refer to a file. Missing targets are errors.
  Removal of a parent and modification/removal of its children is rejected as an
  overlapping plan. List only the parent to remove the entire folder.

Targets use the editor's normal PS2 ISO names: normalized uppercase ASCII
letters/numbers/underscores/dots, maximum 31 characters per component, 8 folder
levels, 10,000 output files, 1,023 subdirectories, and 4 GiB minus one byte per file.
Targets cannot appear in more than one operation. Operations apply as replacements,
additions, then removals. Their order in the text does not override conflict checks.
The final layout must retain a readable `SYSTEM.CNF` and its `BOOT2` executable.
Manifests are limited to 1 MiB and 10,000 operations; ZIPs to 20,000 entries.

## Optional base-game and payload validation

Add either or both of these sections with actual 64-digit SHA-256 values:

```ini
[source-sha256]
SLUS_212.14=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef

[payload-sha256]
files/SLUS_212.14=abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789
```

The values above illustrate syntax only. Replace them with real hashes before
publishing. Source hashes check files inside the user's ISO **before** applying
operations, during review and build. They identify supported game contents even
when the original ISO was dumped with different sector placement. Payload hashes
check the referenced ZIP files during the build's input-hashing pass, before any
output ISO is created. An unreferenced payload-hash entry is an error. Hashes are
optional, but base executable hashes are useful for detecting the wrong game dump.
These checks verify integrity relative to the supplied manifest, not publisher
identity. All output payloads are hashed and read back from the completed image even when no
optional hashes are declared.

## Use a patch

Android/desktop: select the source ISO, patch ZIP and output folder in the NCAA NEXT
tab, then choose the creation/review button. Review every addition, replacement and
removal in the scrolling plan. Confirm **Create ISO** (Android) or **OK** (desktop).
Changing the source/patch selection or archive plan invalidates prior approval;
review again. Output goes into a new `PS2-ISO-build-<UUID>` folder. No source ISO,
existing installation, save, or completed output image is overwritten.

CLI:

```text
java -jar PS2-ISO-Builder-0.4.0.jar review --original original.iso --installer patch.zip
java -jar PS2-ISO-Builder-0.4.0.jar ncaa --original original.iso --installer patch.zip --output output --approval TOKEN_FROM_REVIEW
```

Explicit CLI `ncaa` commands can omit `--approval`; passing a token binds the build
to the reviewed selection and plan. Token checks use file identity/metadata,
manifest operations and ZIP entry metadata. They are a stale-review safeguard,
not a signature. UI builds always pass the reviewed token. Files are streamed
directly from the original ISO and ZIP; no full extraction or mod staging is needed.
Progress, cancellation, interrupted-job recovery and output verification use the
existing builder mechanisms. The original legacy `mod/install.bat` ZIP adapter and
prepared-folder workflow remain available. Unsupported manifests fail explicitly;
they never fall back to executing a script.
