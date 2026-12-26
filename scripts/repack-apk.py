#!/usr/bin/env python3
"""Deterministic APK repack on top of a known-good base APK.

Why this exists: the 1.8.4 APK was assembled by re-zipping extracted
contents, which silently compressed resources.arsc. Android
(targetSdk >= 30) then refuses to install it ("App not installed"),
while zipalign -c and apksigner verify both still pass. The same
failure had already happened once (1.3.0).

Rule: never re-zip an APK from extracted files with default compression.
Instead start from the last known-good APK, keep every entry's order and
compression method, and replace only the entries that intentionally
change. resources.arsc stays STORED exactly as in the base.

Usage:
  repack-apk.py base.apk out-unsigned.apk replacements_dir [remove_list]

replacements_dir holds files at their APK paths (e.g.
assets/public/index.html). Entries present there replace the base entry
of the same path, or are appended (deflated) if new. remove_list is an
optional text file with one APK path per line to drop (e.g. old hashed
web bundle files). Signature entries (META-INF/*.SF/.RSA/MANIFEST.MF)
are always dropped; sign the output afterwards with zipalign + apksigner
and run scripts/check-apk-installable.py against the base before
delivering.
"""
import sys
import zipfile
from pathlib import Path

SIGNATURE_SUFFIXES = (".SF", ".RSA", ".DSA", ".EC")


def is_signature(name):
    return name == "META-INF/MANIFEST.MF" or (
        name.startswith("META-INF/") and name.upper().endswith(SIGNATURE_SUFFIXES)
    )


def main(argv):
    if len(argv) not in (4, 5):
        print(__doc__)
        return 2
    base_path, out_path, repl_dir = argv[1], argv[2], Path(argv[3])
    remove = set()
    if len(argv) == 5:
        remove = {
            line.strip()
            for line in Path(argv[4]).read_text().splitlines()
            if line.strip()
        }
    replacements = {}
    for p in sorted(repl_dir.rglob("*")):
        if p.is_file():
            replacements[p.relative_to(repl_dir).as_posix()] = p.read_bytes()

    base = zipfile.ZipFile(base_path)
    written = set()
    with zipfile.ZipFile(out_path, "w") as out:
        for info in base.infolist():
            name = info.filename
            if is_signature(name) or name in remove:
                continue
            data = replacements.pop(name, None)
            if data is None:
                data = base.read(name)
            # Preserve the base entry's compression method verbatim; this
            # is what keeps resources.arsc STORED.
            zi = zipfile.ZipInfo(name, date_time=info.date_time)
            zi.compress_type = info.compress_type
            zi.external_attr = info.external_attr
            out.writestr(zi, data)
            written.add(name)
        for name, data in sorted(replacements.items()):
            if name in remove:
                continue
            zi = zipfile.ZipInfo(name)
            zi.compress_type = zipfile.ZIP_DEFLATED
            out.writestr(zi, data)
            written.add(name)
    print(f"wrote {out_path}: {len(written)} entries")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
