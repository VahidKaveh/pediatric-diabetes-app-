#!/usr/bin/env python3
"""Installability gate for manually packaged APKs.

Android 11+ (targetSdk >= 30) refuses to install an APK whose
resources.arsc is compressed or not 4-byte aligned
(INSTALL_PARSE_FAILED_RESOURCES_ARSC_COMPRESSED / "App not installed").
zipalign -c does NOT catch a compressed resources.arsc, and apksigner
verify passes on such a file too, so this gate checks the zip structure
directly and, optionally, diffs it against a known-good APK.

Usage:
  check-apk-installable.py candidate.apk [known-good.apk]

Exit 0 = pass, 1 = fail (reasons printed), 2 = usage/io error.
"""
import struct
import sys
import zipfile
from collections import Counter

STORED = 0
# Entries that must never silently disappear versus the known-good build.
# assets/native-bridge.js: Capacitor's bridge init (defines
# nativePromise/nativeCallback/fromNative). It was missing from every
# manually assembled APK through 1.8.5, so every Plugins.* proxy threw
# "w.Capacitor.nativePromise is not a function" on the family phone
# (pairing dead). assets/capacitor.plugins.json: plugin registration
# (empty in 1.8.3, App/LocalNotifications never registered).
CRITICAL = (
    "AndroidManifest.xml", "resources.arsc", "classes.dex",
    "assets/native-bridge.js", "assets/capacitor.plugins.json",
    "assets/capacitor.config.json", "assets/public/index.html",
)


def data_offset(zf, info):
    """Offset of the entry's data in the file (local header + name + extra)."""
    with open(zf.filename, "rb") as fh:
        fh.seek(info.header_offset)
        header = fh.read(30)
    if len(header) < 30 or header[:4] != b"PK\x03\x04":
        return None
    name_len, extra_len = struct.unpack_from("<HH", header, 26)
    return info.header_offset + 30 + name_len + extra_len


def check(path, known_good=None):
    problems = []
    try:
        zf = zipfile.ZipFile(path)
    except Exception as exc:  # noqa: BLE001 - report any unreadable zip
        return [f"not a readable zip/apk: {exc}"]
    infos = zf.infolist()
    names = [i.filename for i in infos]
    by_name = {i.filename: i for i in infos}

    dupes = [n for n, c in Counter(names).items() if c > 1]
    if dupes:
        problems.append(f"duplicate zip entries: {sorted(dupes)}")

    for crit in CRITICAL:
        if crit not in by_name:
            problems.append(f"missing critical entry: {crit}")

    # Presence is not enough: a truncated/empty native-bridge.js
    # reintroduces the 1.8.5 nativePromise defect while passing a
    # name-only check. The real Capacitor 7.6.11 file is ~53 KB and
    # defines cap.nativePromise.
    bridge = by_name.get("assets/native-bridge.js")
    if bridge is not None:
        if bridge.file_size < 10000:
            problems.append(
                f"assets/native-bridge.js is only {bridge.file_size} bytes; "
                "the real Capacitor bridge init is ~53 KB")
        elif b"nativePromise" not in zf.read("assets/native-bridge.js"):
            problems.append(
                "assets/native-bridge.js does not define nativePromise")

    arsc = by_name.get("resources.arsc")
    if arsc is not None:
        if arsc.compress_type != STORED:
            problems.append(
                "resources.arsc is compressed "
                f"(compress_type={arsc.compress_type}); Android targetSdk>=30 "
                "requires it STORED and 4-byte aligned, otherwise install "
                "fails with 'App not installed'"
            )
        else:
            off = data_offset(zf, arsc)
            if off is None:
                problems.append("resources.arsc local header unreadable")
            elif off % 4 != 0:
                problems.append(
                    f"resources.arsc data offset {off} is not 4-byte aligned"
                )

    # Any other STORED entry must also be 4-byte aligned (zipalign rule);
    # a misaligned stored entry is a packaging smell worth failing on.
    for info in infos:
        if info.compress_type == STORED and info.filename != "resources.arsc":
            off = data_offset(zf, info)
            if off is not None and off % 4 != 0:
                problems.append(
                    f"stored entry {info.filename} data offset {off} "
                    "is not 4-byte aligned"
                )

    if known_good:
        try:
            good = zipfile.ZipFile(known_good)
        except Exception as exc:  # noqa: BLE001
            return problems + [f"known-good apk unreadable: {exc}"]
        good_by_name = {i.filename: i for i in good.infolist()}
        # Compression method of every shared entry must match the known-good
        # build; a silent method flip is exactly how 1.8.4 broke.
        for name, info in by_name.items():
            ref = good_by_name.get(name)
            if ref is not None and ref.compress_type != info.compress_type:
                problems.append(
                    f"compression method changed vs known-good: {name} "
                    f"{ref.compress_type} -> {info.compress_type}"
                )
        for crit in CRITICAL:
            if crit in good_by_name and crit not in by_name:
                problems.append(f"critical entry lost vs known-good: {crit}")
    return problems


def main(argv):
    if len(argv) not in (2, 3):
        print(__doc__)
        return 2
    problems = check(argv[1], argv[2] if len(argv) == 3 else None)
    if problems:
        print(f"FAIL {argv[1]}")
        for p in problems:
            print(f"  - {p}")
        return 1
    print(f"PASS {argv[1]}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
