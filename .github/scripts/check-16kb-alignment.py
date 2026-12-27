#!/usr/bin/env python3
"""16 KB page-size alignment report (audit2 #48).

Android 15+ devices with 16 KB pages cannot load native libraries
whose ELF LOAD segments are only 4 KB aligned. This inspects every
.so inside the APK (zip) and reports the minimum p_align of its
PT_LOAD program headers. Report-only: alignment is fixed by the
library vendor (FFmpeg/Media3), so CI warns with the facts instead
of blocking a ship on an upstream binary; --strict makes it fail
once every shipped .so is known 16 KB clean.

Usage: check-16kb-alignment.py <apk> [--strict]
"""
import struct
import sys
import zipfile

PT_LOAD = 1
REQUIRED = 16 * 1024


def min_load_alignment(data: bytes):
    """Minimum PT_LOAD p_align of an ELF image, or None."""
    if len(data) < 64 or data[:4] != b"\x7fELF":
        return None
    is64 = data[4] == 2
    little = data[5] != 2
    endian = "<" if little else ">"
    if is64:
        phoff = struct.unpack_from(endian + "Q", data, 32)[0]
        phentsize = struct.unpack_from(endian + "H", data, 54)[0]
        phnum = struct.unpack_from(endian + "H", data, 56)[0]
        align_offset, align_fmt = 48, "Q"
    else:
        phoff = struct.unpack_from(endian + "I", data, 28)[0]
        phentsize = struct.unpack_from(endian + "H", data, 42)[0]
        phnum = struct.unpack_from(endian + "H", data, 44)[0]
        align_offset, align_fmt = 28, "I"
    aligns = []
    for i in range(phnum):
        base = phoff + i * phentsize
        if base + phentsize > len(data):
            break
        p_type = struct.unpack_from(endian + "I", data, base)[0]
        if p_type != PT_LOAD:
            continue
        aligns.append(
            struct.unpack_from(
                endian + align_fmt, data, base + align_offset
            )[0]
        )
    return min(aligns) if aligns else None


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    strict = "--strict" in argv[2:]
    bad = []
    with zipfile.ZipFile(argv[1]) as apk:
        for name in sorted(apk.namelist()):
            if not name.endswith(".so"):
                continue
            align = min_load_alignment(apk.read(name))
            status = (
                "unknown" if align is None
                else "ok" if align >= REQUIRED
                else "NOT 16KB"
            )
            print(f"{name}: min LOAD p_align={align} {status}")
            if align is None or align < REQUIRED:
                bad.append(name)
    if bad:
        msg = (
            "16 KB alignment: "
            + ", ".join(bad)
            + " would not load on 16 KB-page devices; "
            "needs an upstream rebuild."
        )
        print(f"::error::{msg}" if strict else f"::warning::{msg}")
        return 1 if strict else 0
    print("All native libraries are 16 KB aligned.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
