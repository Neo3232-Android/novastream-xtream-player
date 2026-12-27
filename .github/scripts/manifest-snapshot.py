#!/usr/bin/env python3
"""Merged-manifest snapshot gate (audit2 #46).

Library manifests merge permissions and exported components into
the shipped APK silently. This extracts a stable, sorted summary
(permissions, exported components, debuggable/allowBackup flags)
from `aapt2 dump xmltree` output and compares it with the
committed snapshot at config/merged-manifest-snapshot.txt.

Bootstrap: while no snapshot is committed, the generated summary
is written to the path given by --write and uploaded by CI for
review/commit; the step warns instead of failing. Once committed,
any drift fails until the snapshot is deliberately updated.

Usage:
  manifest-snapshot.py <xmltree.txt> [--snapshot PATH] [--write PATH]
"""
import pathlib
import re
import sys

# aapt2 xmltree lines look like:
#   E: uses-permission (line=..)
#     A: android:name(0x01010003)="android.permission.INTERNET" (Raw: ..)
#   E: activity (line=..)
#     A: android:name(...)="com.example.Main" ..
#     A: android:exported(...) = true
ELEMENT = re.compile(r"^(\s*)E: (\S+)")
ATTR = re.compile(r'A: android:(\w+)\([^)]*\)\s*=\s*(?:"([^"]*)"|(\S+))')
COMPONENTS = {"activity", "activity-alias", "service", "receiver", "provider"}


def summarize(xmltree: str) -> list:
    lines = []
    current = None  # (indent, tag, attrs dict)
    stack = []

    def flush(entry):
        if entry is None:
            return
        _, tag, attrs = entry
        name = attrs.get("name", "")
        if tag == "uses-permission" and name:
            lines.append(f"permission {name}")
        elif tag in COMPONENTS and name:
            exported = attrs.get("exported", "unspecified")
            lines.append(f"component {tag} {name} exported={exported}")
        elif tag == "application":
            for flag in ("debuggable", "allowBackup", "usesCleartextTraffic"):
                if flag in attrs:
                    lines.append(f"application {flag}={attrs[flag]}")

    for raw in xmltree.splitlines():
        m = ELEMENT.match(raw)
        if m:
            indent = len(m.group(1))
            while stack and stack[-1][0] >= indent:
                flush(stack.pop())
            entry = (indent, m.group(2), {})
            stack.append(entry)
            current = entry
            continue
        a = ATTR.search(raw)
        if a and stack:
            value = a.group(2) if a.group(2) is not None else a.group(3)
            stack[-1][2][a.group(1)] = value
    while stack:
        flush(stack.pop())
    return sorted(set(lines))


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    xmltree = pathlib.Path(argv[1]).read_text(errors="replace")
    snapshot_path = pathlib.Path("config/merged-manifest-snapshot.txt")
    write_path = None
    args = argv[2:]
    while args:
        if args[0] == "--snapshot" and len(args) > 1:
            snapshot_path = pathlib.Path(args[1])
            args = args[2:]
        elif args[0] == "--write" and len(args) > 1:
            write_path = pathlib.Path(args[1])
            args = args[2:]
        else:
            print(f"unknown argument: {args[0]}")
            return 2
    summary = "\n".join(summarize(xmltree)) + "\n"
    if write_path is not None:
        write_path.write_text(summary)
    if not snapshot_path.exists():
        print(
            "::warning::No merged-manifest snapshot committed yet "
            "(bootstrap). Generated summary uploaded for "
            "review/commit; enforcement starts once committed."
        )
        print(summary)
        return 0
    expected = snapshot_path.read_text()
    if summary != expected:
        print("::error::Merged manifest drifted from "
              f"{snapshot_path}. Review the diff; update the "
              "snapshot deliberately if the change is intended.")
        exp = set(expected.splitlines())
        got = set(summary.splitlines())
        for line in sorted(got - exp):
            print(f"  + {line}")
        for line in sorted(exp - got):
            print(f"  - {line}")
        return 1
    print("Merged manifest matches committed snapshot.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
