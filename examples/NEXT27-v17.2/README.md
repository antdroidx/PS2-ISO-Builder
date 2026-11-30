# NEXT27 v17.2 install.txt example

[Download/view install.txt](install.txt). Requires **PS2 ISO Builder 0.4.0 or newer**.
This is a full-install manifest for an **original NCAA Football 06 USA ISO**, not
an incremental updater for an already-patched NEXT ISO.

Create your patch ZIP with this structure:

```text
install.txt
mod/
  SLUS_212.14
  DATA/
    ANIMDATA.DAT
    ...the other DATA files listed in [replace]...
```

Keep `install.txt` beside `mod/`. One outer wrapper folder is also supported if
both are inside it. Payload paths are case-sensitive. Copy the **19 replacement
files named in the manifest** from the official v17.2 installer's `mod/` directory,
keeping the same subdirectories. Do not substitute v17.1 files: the included
payload SHA-256 checks identify the actual v17.2 content.

You do not need ImgBurn, START.BAT, powershell.ps1 or mod/install.bat. Omit the
empty FE.QKL, GAME.QKL and PL.QKL placeholders as well: START.BAT deletes those
after copying, so this manifest removes the originals without installing the
placeholders. No game/patch payloads are included in this example directory.

## What the manifest does

- Replaces 19 files. This official release adds no new paths.
- Removes 4 complete folders: EACN, MMNCDEMO, NETGUI and ONLINE.
- Removes 27 individual DATA files. The official `DATA/*.qkl` and
  `DATA/CAFE*.DAT` patterns are expanded into explicit original-game paths.
- Validates the original SYSTEM.CNF and SLUS_212.14 file hashes. Different ISO
  sector layouts are supported when these file contents match.
- Validates SHA-256 for every replacement payload before writing an output image.

Deletion instructions come from **START.BAT in the official v17.2 installer**,
including its post-copy cleanup order. The matching mod/install.bat cleanup was
also checked. Scripts are read as documentation and never executed.

Official source: [NEXT 27 v17.2 release](https://github.com/ncaanext/ncaa-next-27/releases/tag/v17.2),
asset `1-NEXT27-V17.2-ISO-INSTALLER.zip` (1,348,205,279 bytes).
The local archive was verified against GitHub's published asset SHA-256:

```text
73e1fc32250a2dea029c93996b249da0ff57c3ade5b99ab07ebc72b0c33f9d24
```

See the [format guide](../../docs/PATCH_FORMAT.md) for general manifest syntax.
