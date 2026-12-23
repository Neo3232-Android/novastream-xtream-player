#!/usr/bin/env python3
"""APK size analyzer (report-only): category + top-file breakdown,
compared against a committed baseline JSON when present.

Usage: apk-size-report.py <apk> [--baseline config/apk-size-baseline.json]
       [--json-out report.json] [--summary-md summary.md]
Never fails on growth (report-only first); fails only if the APK
cannot be read. Growth over the warning threshold prints a
GitHub Actions ::warning:: so bloat is visible, not blocking.
"""
import argparse
import json
import os
import sys
import zipfile

WARN_GROWTH_BYTES = 512 * 1024
WARN_GROWTH_RATIO = 0.03


def category(name: str) -> str:
    if name.startswith("lib/"):
        parts = name.split("/")
        return "lib/" + (parts[1] if len(parts) > 1 else "?")
    if name.endswith(".dex"):
        return "dex"
    if name.startswith("res/"):
        return "res"
    if name.startswith("assets/"):
        return "assets"
    if name == "resources.arsc":
        return "resources.arsc"
    if name.startswith("META-INF/"):
        return "META-INF"
    return "other"


def analyze(path: str) -> dict:
    cats: dict[str, dict[str, int]] = {}
    files = []
    with zipfile.ZipFile(path) as zf:
        for info in zf.infolist():
            if info.is_dir():
                continue
            cat = category(info.filename)
            bucket = cats.setdefault(cat, {"raw": 0, "compressed": 0, "files": 0})
            bucket["raw"] += info.file_size
            bucket["compressed"] += info.compress_size
            bucket["files"] += 1
            files.append({
                "name": info.filename,
                "raw": info.file_size,
                "compressed": info.compress_size,
            })
    files.sort(key=lambda f: f["compressed"], reverse=True)
    return {
        "apk": os.path.basename(path),
        "totalBytes": os.path.getsize(path),
        "categories": dict(sorted(cats.items(), key=lambda kv: -kv[1]["compressed"])),
        "topFiles": files[:25],
    }


def mib(n: int) -> str:
    return f"{n / 1024 / 1024:.2f} MiB"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--baseline")
    ap.add_argument("--json-out")
    ap.add_argument("--summary-md")
    args = ap.parse_args()

    report = analyze(args.apk)
    lines = [
        "### APK size report (report-only)",
        "",
        f"Release APK: **{report['totalBytes']} bytes ({mib(report['totalBytes'])})**",
        "",
        "| Category | Compressed | Raw | Files |",
        "|---|---:|---:|---:|",
    ]
    for cat, b in report["categories"].items():
        lines.append(f"| {cat} | {mib(b['compressed'])} | {mib(b['raw'])} | {b['files']} |")
    lines += ["", "Top files by compressed size:", ""]
    for f in report["topFiles"][:10]:
        lines.append(f"- `{f['name']}` — {mib(f['compressed'])} compressed / {mib(f['raw'])} raw")

    if args.baseline and os.path.isfile(args.baseline):
        with open(args.baseline, encoding="utf-8") as fh:
            base = json.load(fh)
        base_total = int(base.get("totalBytes", 0))
        if base_total > 0:
            delta = report["totalBytes"] - base_total
            ratio = delta / base_total
            lines += ["", f"Baseline: {base_total} bytes ({base.get('version', 'unknown')}); "
                          f"delta {delta:+d} bytes ({ratio:+.2%})."]
            report["baseline"] = {"totalBytes": base_total, "deltaBytes": delta}
            if delta > WARN_GROWTH_BYTES and ratio > WARN_GROWTH_RATIO:
                print(f"::warning::APK grew {delta} bytes ({ratio:.2%}) vs baseline; "
                      "check the size report for bloat (report-only, not blocking)")
    else:
        lines += ["", "No committed size baseline yet; this report is the first snapshot."]

    text = "\n".join(lines) + "\n"
    print(text)
    if args.summary_md:
        with open(args.summary_md, "a", encoding="utf-8") as fh:
            fh.write(text)
    if args.json_out:
        with open(args.json_out, "w", encoding="utf-8") as fh:
            json.dump(report, fh, indent=2)
    return 0


if __name__ == "__main__":
    sys.exit(main())
