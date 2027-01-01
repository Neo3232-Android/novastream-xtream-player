#!/usr/bin/env python3
"""Preflight prevention checks (Mohammed, 2026-12-25).

Catches locally, before spending a CI run, the mistake classes that
failed CI on 2026-12-25:
  * illegal Kotlin string escapes (Regex("\\s+") -- run 51847496870)
  * invalid regex patterns
  * stale guard-test expectations (idle-alpha 0.34, poster order)
  * unbalanced Kotlin syntax, duplicate imports, unguarded new APIs
  * app-code changes without a version bump

Hard failures = real breakage. Style = warnings only.
Honest limit: no kotlinc/Android SDK on this VM, so this is a
lexer-level parse, not a compile; CI still proves compilation.

Usage:
  preflight_checks.py              # audit working-tree diff vs HEAD
  PREFLIGHT_BASE=HEAD~1 preflight_checks.py   # audit a commit range
  preflight_checks.py --self-test  # seeded bad examples must be caught
"""
import os
import pathlib
import re
import subprocess
import sys
import tempfile

ROOT = pathlib.Path.cwd()
FAILURES = []
WARNINGS = []


def fail(msg):
    FAILURES.append(msg)
    print(f"FAIL: {msg}")


def warn(msg):
    WARNINGS.append(msg)
    print(f"WARN: {msg}")


def git(*args):
    return subprocess.run(["git", *args], capture_output=True, text=True).stdout


def changed_files(base):
    files = set()
    if base:
        files.update(git("diff", "--name-only", base, "HEAD").splitlines())
    files.update(git("diff", "--name-only", "HEAD").splitlines())
    files.update(git("ls-files", "--others", "--exclude-standard").splitlines())
    return sorted(f for f in files if f)


def diff_text(base):
    if base:
        return git("diff", base, "HEAD") + git("diff", "HEAD")
    return git("diff", "HEAD")


# ---------------------------------------------------------------- lexer
VALID_ESCAPES = set('btnr\'"$\\')
# \uXXXX handled separately; anything else in a regular string is a
# Kotlin compile error ("unsupported escape sequence").


def lex_kotlin(path, src):
    """Return (errors, string_literals) where literals are
    (kind, raw_content, line) with kind 'string' or 'raw'."""
    errors = []
    literals = []
    i, n, line = 0, len(src), 1
    stack = []  # (char, line)
    pairs = {")": "(", "]": "[", "}": "{"}
    while i < n:
        c = src[i]
        if c == "\n":
            line += 1
            i += 1
            continue
        if src.startswith("//", i):
            j = src.find("\n", i)
            i = n if j == -1 else j
            continue
        if src.startswith("/*", i):
            depth, start = 1, line
            i += 2
            while i < n and depth:
                if src.startswith("/*", i):
                    depth += 1
                    i += 2
                elif src.startswith("*/", i):
                    depth -= 1
                    i += 2
                else:
                    if src[i] == "\n":
                        line += 1
                    i += 1
            if depth:
                errors.append(f"{path}:{start}: unterminated block comment")
            continue
        if src.startswith('"""', i):
            start = line
            # Content may end with a quote (""""...x""""):
            # the delimiter is the LAST three quotes, so skip
            # a candidate immediately followed by another quote.
            j = src.find('"""', i + 3)
            while j != -1 and j + 3 < n and src[j + 3] == '"':
                j = src.find('"""', j + 1)
            if j == -1:
                errors.append(f"{path}:{start}: unterminated raw string")
                break
            literals.append(("raw", src[i + 3:j], start))
            line += src.count("\n", i, j)
            i = j + 3
            continue
        if c == '"':
            start, buf, j = line, [], i + 1
            closed = False
            template_depth = 0
            while j < n:
                ch = src[j]
                if ch == "\n":
                    if template_depth:
                        line += 1
                        buf.append(ch)
                        j += 1
                        continue
                    break
                if template_depth:
                    # Inside ${...}: code, may span lines and contain
                    # nested strings; only brace depth matters here.
                    if ch == '"':
                        j += 1
                        while j < n and src[j] not in '"\n':
                            j += 2 if src[j] == "\\" else 1
                        j += 1
                        continue
                    if ch == "{":
                        template_depth += 1
                    elif ch == "}":
                        template_depth -= 1
                    buf.append(ch)
                    j += 1
                    continue
                if ch == "$" and j + 1 < n and src[j + 1] == "{":
                    template_depth = 1
                    buf.append("${")
                    j += 2
                    continue
                if ch == "\\":
                    nxt = src[j + 1] if j + 1 < n else ""
                    if nxt == "u":
                        hexpart = src[j + 2:j + 6]
                        if not re.fullmatch(r"[0-9a-fA-F]{4}", hexpart or ""):
                            errors.append(
                                f"{path}:{start}: invalid unicode escape \\u{hexpart}")
                        buf.append(src[j:j + 6])
                        j += 6
                        continue
                    if nxt not in VALID_ESCAPES:
                        errors.append(
                            f"{path}:{start}: unsupported escape sequence "
                            f"\\{nxt} in string (Kotlin compile error; "
                            f"use a raw string \"\"\"...\"\"\" for regex)")
                    buf.append(src[j:j + 2])
                    j += 2
                    continue
                if ch == '"':
                    closed = True
                    break
                buf.append(ch)
                j += 1
            if not closed:
                errors.append(f"{path}:{start}: unterminated string literal")
                i = j
                continue
            literals.append(("string", "".join(buf), start))
            i = j + 1
            continue
        if c == "'":
            # Char literal: 'x', '\n', '\'' -- but apostrophes can also
            # appear in comments (handled) -- only treat as char when
            # it closes within a few chars on the same line.
            m = re.match(r"'(\\.|[^'\\\n])'", src[i:])
            if m:
                esc = m.group(1)
                if esc.startswith("\\") and esc[1] not in VALID_ESCAPES and esc[1] != "u":
                    errors.append(f"{path}:{line}: unsupported escape {esc} in char literal")
                i += m.end()
                continue
            i += 1
            continue
        if c in "([{":
            stack.append((c, line))
        elif c in ")]}":
            if not stack or stack[-1][0] != pairs[c]:
                errors.append(f"{path}:{line}: unmatched '{c}'")
            else:
                stack.pop()
        i += 1
    for ch, ln in stack:
        errors.append(f"{path}:{ln}: unclosed '{ch}'")
    return errors, literals


def decode_kotlin_string(raw):
    out, i = [], 0
    simple = {"n": "\n", "t": "\t", "b": "\b", "r": "\r",
              "'": "'", '"': '"', "$": "$", "\\": "\\"}
    while i < len(raw):
        if raw[i] == "\\" and i + 1 < len(raw):
            nxt = raw[i + 1]
            if nxt == "u" and re.fullmatch(r"[0-9a-fA-F]{4}", raw[i + 2:i + 6] or ""):
                out.append(chr(int(raw[i + 2:i + 6], 16)))
                i += 6
            elif nxt in simple:
                out.append(simple[nxt])
                i += 2
            else:
                out.append(raw[i:i + 2])  # already reported as illegal
                i += 2
        else:
            out.append(raw[i])
            i += 1
    return "".join(out)


# ---------------------------------------------------------------- regex
def check_regexes(path, src, literals):
    """Compile every Regex("...") / Regex(\"\"\"...\"\"\") pattern."""
    # Map literal start offsets is complex; instead re-scan source for
    # Regex( followed by a string literal, in order, and match against
    # the lexer's literals by content position order.
    pattern_srcs = []
    for m in re.finditer(r'Regex\s*\(\s*', src):
        pos, parts, kind = m.end(), [], "raw"
        while True:
            while pos < len(src) and src[pos] in " \t\r\n":
                pos += 1
            if src.startswith('"""', pos):
                end = src.find('"""', pos + 3)
                if end == -1:
                    break
                parts.append(src[pos + 3:end])
                pos = end + 3
            elif pos < len(src) and src[pos] == '"':
                kind = "string"
                j, buf = pos + 1, []
                while j < len(src) and src[j] not in '"\n':
                    if src[j] == "\\" and j + 1 < len(src):
                        buf.append(src[j:j + 2]); j += 2
                    else:
                        buf.append(src[j]); j += 1
                parts.append(decode_kotlin_string("".join(buf)))
                pos = j + 1
            else:
                break
            save = pos
            while pos < len(src) and src[pos] in " \t\r\n":
                pos += 1
            if pos < len(src) and src[pos] == "+":
                pos += 1
                continue
            pos = save
            break
        if parts:
            pattern_srcs.append(("raw", "".join(parts),
                                 src.count("\n", 0, m.start()) + 1))
    for kind, raw, line in pattern_srcs:
        pattern = raw if kind == "raw" else decode_kotlin_string(raw)
        # Java/Kotlin regex -> Python: strip inline flags Python also
        # supports ((?i) etc. are fine); \d\s\w are fine.
        py_pattern = (pattern.replace(r"\p{L}", "[A-Za-z]")
                      .replace(r"\p{N}", "[0-9]")
                      .replace(r"\p{M}", "")
                      .replace(r"\p{Alnum}", "[A-Za-z0-9]"))
        # Any other Java Unicode class: approximate for syntax check.
        py_pattern = re.sub(r"\\p\{[A-Za-z]+\}", "[A-Za-z]", py_pattern)
        try:
            compiled = re.compile(py_pattern)
            compiled.search("sample <br> text 123 S01E02")
        except re.error as exc:
            fail(f"{path}:{line}: invalid regex {pattern!r}: {exc}")
    return len(pattern_srcs)


# ---------------------------------------------------------------- imports / API
# symbol -> minimum API level; using it without a guard in the same
# file is the NewApi lint failure class (RuntimeShader, 2026-12-25).
API_SYMBOLS = {
    "RuntimeShader": 33,
    "setFloatUniform": 33,
    "RenderEffect": 31,
    "createBlurEffect": 31,
    "POST_NOTIFICATIONS": 33,
    "READ_MEDIA_IMAGES": 33,
    "READ_MEDIA_VIDEO": 33,
    "READ_MEDIA_AUDIO": 33,
    "NEARBY_WIFI_DEVICES": 33,
    "USE_EXACT_ALARM": 33,
    "SCHEDULE_EXACT_ALARM": 31,
    "BLUETOOTH_CONNECT": 31,
    "BLUETOOTH_SCAN": 31,
}


def check_imports_api(path, src, added_imports=None):
    imports = re.findall(r"^import\s+([\w.]+)(?:\s+as\s+\w+)?\s*$", src, re.M)
    seen = set()
    for imp in imports:
        if imp in seen:
            fail(f"{path}: duplicate import {imp}")
        seen.add(imp)
    if imports != sorted(imports):
        warn(f"{path}: imports not sorted (style only)")
    body = re.sub(r"^import .*$", "", src, flags=re.M)
    for imp in imports:
        name = imp.rsplit(".", 1)[-1]
        if added_imports is not None and imp not in added_imports:
            continue
        if name == "*":
            warn(f"{path}: wildcard import {imp} (style only)")
        elif name not in body:
            warn(f"{path}: possibly unused import {imp} (style only)")
    for symbol, level in API_SYMBOLS.items():
        if re.search(rf"\b{re.escape(symbol)}\b", body):
            guarded = (
                f"RequiresApi({level}" in src
                or f"RequiresApi(Build.VERSION_CODES" in src
                or "SDK_INT >=" in src
                or "SDK_INT <" in src
            )
            if not guarded:
                fail(f"{path}: {symbol} needs API {level} but no "
                     f"@RequiresApi/SDK_INT guard in file (NewApi lint)")


# ---------------------------------------------------------------- guard sync
DISTINCTIVE_NUM = re.compile(r"(?<![\w.])\d+\.\d+")


def numeric_changes(diff):
    """(removed, added) distinctive numeric literals in main sources."""
    removed, added = set(), set()
    current = ""
    for line in diff.splitlines():
        if line.startswith("+++ b/"):
            current = line[6:]
            continue
        if "src/main" not in current or not current.endswith(".kt"):
            continue
        if line.startswith("-") and not line.startswith("---"):
            removed.update(DISTINCTIVE_NUM.findall(line[1:]))
        elif line.startswith("+") and not line.startswith("+++"):
            added.update(DISTINCTIVE_NUM.findall(line[1:]))
    return removed - added, added - removed


def check_guard_sync(diff, changed, test_files, relevant=None):
    removed, added = numeric_changes(diff)
    if not removed:
        return
    changed_set = set(changed)
    scope = [tf for tf, _ in relevant] if relevant else test_files
    # Generic literals are not distinctive guard values:
    # deleting code that mentioned 0.0/1.0/0.001 must not
    # demand touching unrelated tests that use them.
    # 0.05: generic (WCAG contrast offset in tests vs a
    # removed progress weight in main, Phase 7 false hit).
    removed -= {"0.0", "1.0", "0.001", "0.5", "2.0", "0.05"}
    for old in sorted(removed):
        for tf in scope:
            if tf in changed_set:
                continue
            text = (ROOT / tf).read_text(errors="ignore")
            # 0.5f (removed aspect clamp) must not match an
            # unrelated 0.5s comment: optional float suffix,
            # then no letter/digit/dot may follow.
            if re.search(
                rf"(?<![\d.]){re.escape(old)}[fF]?(?![\d.a-zA-Z])",
                text,
            ):
                fail(f"stale guard: main value {old} changed "
                     f"(now {sorted(added) or 'removed'}) but {tf} still "
                     f"expects {old} and was not updated in this diff")


def relevant_tests(changed, test_files):
    symbols = set()
    for f in changed:
        if f.endswith(".kt") and "src/main" in f and (ROOT / f).exists():
            src = (ROOT / f).read_text(errors="ignore")
            symbols.update(re.findall(
                r"^(?:internal |private |public )?(?:object|class|interface) (\w+)",
                src, re.M))
            symbols.add(pathlib.Path(f).stem)
    relevant = []
    for tf in test_files:
        if tf in changed:
            relevant.append((tf, "changed in diff"))
            continue
        text = (ROOT / tf).read_text(errors="ignore")
        hits = [s for s in symbols if re.search(rf"\b{re.escape(s)}\b", text)]
        if hits:
            relevant.append((tf, "references " + ", ".join(sorted(hits)[:4])))
    return relevant



# ---------------------------------------------------------------- registry
def _kotlin_fields(src, class_name):
    m = re.search(
        rf"data class {class_name}\((.*?)^\)", src, re.S | re.M)
    if not m:
        return set()
    return set(re.findall(r"^\s+val (\w+)", m.group(1), re.M))


def _registry_set(src, name):
    m = re.search(rf"val {name} = setOf\((.*?)\)", src, re.S)
    if not m:
        return set()
    return set(re.findall(r'"(\w+)"', m.group(1)))


def check_settings_registry(changed):
    """v1.2.336 root cause: a ViewerSettings-only marker was put
    in viewerFields, breaking the registry invariant that every
    classified field is an AppSettings field. Catch it statically
    in seconds instead of after a 4-minute CI unit-test job."""
    names = {pathlib.Path(f).name for f in changed}
    if not names & {"Models.kt", "ViewerProfiles.kt",
                    "SettingsRegistry.kt"}:
        return
    def find(name):
        hits = [q for q in ROOT.rglob(name)
                if "src/main" in str(q)]
        return hits[0].read_text(errors="ignore") if hits else ""
    app_fields = _kotlin_fields(find("Models.kt"), "AppSettings")
    viewer_fields = _kotlin_fields(
        find("ViewerProfiles.kt"), "ViewerSettings")
    registry = find("SettingsRegistry.kt")
    if not app_fields or not registry:
        return
    viewer_only = _registry_set(registry, "viewerOnlyFields")
    classified_viewer = _registry_set(registry, "viewerFields")
    bad = classified_viewer - app_fields - viewer_only
    if bad:
        fail("settings registry: viewerFields entries are not "
             f"AppSettings fields or viewerOnlyFields: {sorted(bad)}")
    overlap = viewer_only & app_fields
    if overlap:
        fail("settings registry: viewerOnlyFields must not be "
             f"AppSettings fields: {sorted(overlap)}")
    unclassified = viewer_fields - classified_viewer - viewer_only
    if unclassified:
        fail("settings registry: ViewerSettings fields not "
             f"classified: {sorted(unclassified)}")


def check_workflow_scripts():
    """emulator-runner script: is sh -c single-line; a YAML
    block scalar truncates to its first line (v1.2.339/340)."""
    wf = ROOT / ".github" / "workflows" / "android.yml"
    if not wf.exists():
        return
    for i, line in enumerate(
            wf.read_text(errors="ignore").splitlines(), 1):
        if re.match(r"\s+script:\s*[|>]", line):
            fail(f"workflow android.yml:{i} emulator script must "
                 "be one line, not a block scalar")

# ---------------------------------------------------------------- main audit
def audit(changed, diff):
    kt_changed = [f for f in changed if f.endswith(".kt") and (ROOT / f).exists()]
    test_files = sorted(
        str(p.relative_to(ROOT)) for p in ROOT.rglob("*.kt")
        if "src/test" in str(p) or "src/androidTest" in str(p))
    regex_count = 0
    for f in kt_changed:
        src = (ROOT / f).read_text(errors="ignore")
        errors, literals = lex_kotlin(f, src)
        for e in errors:
            fail(e)
        regex_count += check_regexes(f, src, literals)
        added = set(re.findall(r"^\+import\s+([\w.]+)", diff, re.M))
        check_imports_api(f, src, added)
    print(f"kotlin files parsed: {len(kt_changed)}, regexes compiled: {regex_count}")

    check_settings_registry(changed)
    check_workflow_scripts()
    rel = relevant_tests(changed, test_files)
    check_guard_sync(diff, changed, test_files, rel)
    print("relevant tests touched/referencing changed code:")
    for tf, why in rel[:30]:
        print(f"  {tf} ({why})")
    if not rel:
        print("  (none)")

    main_changed = [f for f in changed if "src/main" in f]
    if main_changed:
        version_diff = [l for l in diff.splitlines()
                        if ("versionName" in l or "versionCode" in l)
                        and l[:1] in "+-"]
        if not version_diff:
            fail("app code changed but versionName/versionCode not bumped "
                 "in this diff")
        else:
            print("version bump present in diff")


# ---------------------------------------------------------------- self-test
def self_test():
    cases = []

    def run_case(name, files, diff, expect_fail_substr, changed=None):
        global FAILURES, WARNINGS, ROOT
        FAILURES, WARNINGS = [], []
        with tempfile.TemporaryDirectory() as td:
            root = pathlib.Path(td)
            for rel, content in files.items():
                p = root / rel
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text(content)
            old_root = ROOT
            ROOT = root
            try:
                audit(changed if changed is not None else sorted(files), diff)
            finally:
                ROOT = old_root
        caught = any(expect_fail_substr in f for f in FAILURES)
        cases.append((name, caught, list(FAILURES)))
        print(f"self-test {name}: {'CAUGHT' if caught else 'MISSED'} "
              f"({FAILURES})")

    # 1. The exact 2026-12-25 compile error: Regex("\s+") regular string.
    run_case(
        "bad-regex-escape",
        {"data/src/main/java/X.kt":
         'object X { fun f(s: String) = s.replace(Regex("\\s+"), " ") }\n',
         "app/build.gradle.kts": 'versionName = "1.2.261"\n'},
        '+++ b/data/src/main/java/X.kt\n+Regex("\\s+")\n'
        '+++ b/app/build.gradle.kts\n+versionName = "1.2.261"\n',
        "unsupported escape")
    # 2. Invalid regex pattern in a raw string.
    run_case(
        "invalid-regex-pattern",
        {"data/src/main/java/X.kt":
         'object X { val r = Regex("""[unclosed""") }\n',
         "app/build.gradle.kts": 'versionName = "1.2.261"\n'},
        '+++ b/app/build.gradle.kts\n+versionName = "1.2.261"\n',
        "invalid regex")
    # 3. Unbalanced Kotlin syntax.
    run_case(
        "unbalanced-syntax",
        {"ui/src/main/java/Y.kt":
         "object Y { fun f() { if (true) { println(1) } }\n",
         "app/build.gradle.kts": 'versionName = "1.2.261"\n'},
        '+++ b/app/build.gradle.kts\n+versionName = "1.2.261"\n',
        "unclosed")
    # 4. Stale guard: main alpha 0.34 -> 0.40, test still expects 0.34.
    run_case(
        "stale-guard",
        {"ui/src/main/java/Glow.kt":
         "object Glow { const val IDLE_ALPHA = 0.40f }\n",
         "app/src/test/java/GlowTest.kt":
         "class GlowTest { fun t() { assert(Glow.IDLE_ALPHA == 0.34f) } }\n",
         "app/build.gradle.kts": 'versionName = "1.2.261"\n'},
        "+++ b/ui/src/main/java/Glow.kt\n"
        "-    const val IDLE_ALPHA = 0.34f\n"
        "+    const val IDLE_ALPHA = 0.40f\n"
        '+++ b/app/build.gradle.kts\n+versionName = "1.2.261"\n',
        "stale guard",
        changed=["ui/src/main/java/Glow.kt", "app/build.gradle.kts"])
    # 5. Unguarded API 33 symbol (NewApi lint class).
    run_case(
        "unguarded-api",
        {"ui/src/main/java/Shader.kt":
         "import android.graphics.RuntimeShader\n"
         "object Shader { fun f() = RuntimeShader(\"x\") }\n",
         "app/build.gradle.kts": 'versionName = "1.2.261"\n'},
        '+++ b/app/build.gradle.kts\n+versionName = "1.2.261"\n',
        "needs API 33")
    # 6. App code changed, no version bump.
    run_case(
        "missing-version-bump",
        {"ui/src/main/java/Z.kt": "object Z { val a = 1 }\n"},
        "+++ b/ui/src/main/java/Z.kt\n+object Z { val a = 1 }\n",
        "not bumped")
    # 7. Clean change passes (raw-string regex, bumped version).
    global FAILURES, WARNINGS
    FAILURES, WARNINGS = [], []
    with tempfile.TemporaryDirectory() as td:
        root = pathlib.Path(td)
        for rel, content in {
            "data/src/main/java/X.kt":
                'object X { fun f(s: String) = '
                's.replace(Regex("""\\s+"""), " ") }\n',
            "app/build.gradle.kts": 'versionName = "1.2.261"\n',
        }.items():
            p = root / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(content)
        old_root = ROOT
        globals()["ROOT"] = root
        try:
            audit(["data/src/main/java/X.kt", "app/build.gradle.kts"],
                  '+++ b/app/build.gradle.kts\n+versionName = "1.2.261"\n')
        finally:
            globals()["ROOT"] = old_root
    clean_ok = not FAILURES
    cases.append(("clean-change-passes", clean_ok, list(FAILURES)))
    print(f"self-test clean-change-passes: {'OK' if clean_ok else 'FAILED'}")
    # 8. Removed 0.5f must not stale-match an unrelated 0.5s
    # comment in a relevant test (batch 4 false positive).
    FAILURES, WARNINGS = [], []
    with tempfile.TemporaryDirectory() as td:
        root = pathlib.Path(td)
        for rel, content in {
            "ui/src/main/java/Glow.kt":
                "object Glow { val a = 1 }\n",
            "app/src/test/java/GlowTest.kt":
                "class GlowTest { // ~0.5s budget\n"
                " fun t() { assert(Glow.a == 1) } }\n",
            "app/build.gradle.kts": 'versionName = "1.2.266"\n',
        }.items():
            p = root / rel
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(content)
        old_root = ROOT
        globals()["ROOT"] = root
        try:
            audit(
                ["ui/src/main/java/Glow.kt",
                 "app/build.gradle.kts"],
                "+++ b/ui/src/main/java/Glow.kt\n"
                "-    val aspect = x.coerceIn(0.5f, 2.4f)\n"
                '+++ b/app/build.gradle.kts\n'
                '+versionName = "1.2.266"\n',
            )
        finally:
            globals()["ROOT"] = old_root
    unit_ok = not FAILURES
    cases.append(("unit-suffix-not-stale", unit_ok, list(FAILURES)))
    print(
        "self-test unit-suffix-not-stale: "
        f"{'OK' if unit_ok else 'FAILED'}"
    )

    # 9. v1.2.336: viewer-only marker classified as a viewer
    # field without viewerOnlyFields must be caught statically.
    run_case(
        "registry-viewer-only-marker",
        {"core/src/main/java/com/neo/novastream/data/Models.kt":
         "data class AppSettings(\n    val accent: String = \"x\",\n)\n",
         "core/src/main/java/com/neo/novastream/data/ViewerProfiles.kt":
         "data class ViewerSettings(\n"
         "    val accent: String = \"x\",\n"
         "    val accentDefaultVersion: Int = 0,\n)\n",
         "core/src/main/java/com/neo/novastream/data/SettingsRegistry.kt":
         "object SettingsRegistry {\n"
         "    val viewerFields = setOf(\"accent\", "
         "\"accentDefaultVersion\")\n}\n",
         "app/build.gradle.kts": 'versionName = "1.2.338"\n'},
        '+++ b/app/build.gradle.kts\n+versionName = "1.2.338"\n',
        "settings registry")

    missed = [n for n, ok, _ in cases if not ok]
    if missed:
        print(f"SELF-TEST FAILED: missed {missed}")
        return 1
    print(f"SELF-TEST OK: {len(cases)}/{len(cases)} seeded cases correct")
    return 0


def main():
    if "--self-test" in sys.argv:
        return self_test()
    base = os.environ.get("PREFLIGHT_BASE") or None
    changed = changed_files(base)
    print("changed files:", ", ".join(changed) if changed else "(clean tree)")
    audit(changed, diff_text(base))
    if FAILURES:
        print(f"PREFLIGHT CHECKS FAILED ({len(FAILURES)} hard failures)")
        return 1
    print(f"PREFLIGHT CHECKS OK ({len(WARNINGS)} style warnings)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
