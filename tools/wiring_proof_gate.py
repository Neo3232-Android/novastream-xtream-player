#!/usr/bin/env python3
"""Wiring Proof Gate (Mohammed 2027-01-01, hardened).

Canonical copy lives in the repo (tools/wiring_proof_gate.py);
~/workspace/agent-power/wiring_proof_gate.py delegates here.
Local gate and CI both run this file. Candidate until GT6
regardless of PASS - this gate proves wiring, not device feel.

Fails (exit 1) when any of these hold:
1. Coverage: a changed main .kt file (git diff vs --base,
   default HEAD~1, plus untracked) is in no claim's "files"
   list and has no unexpired coverage_exempt entry
   {file, reason, expiry}. Claims cannot be self-authored
   around a change: touching main code forces a claim or an
   explicit, expiring exemption.
2. Claim/test match: every claim names test_file and
   test_must_reference tokens; each token must appear in the
   extracted FULL body of behaviour_test in that file. A
   neighbouring test no longer proves a claim.
3. Call-site receiver/path: code_entry must be
   Receiver.symbol. A call site counts only as
   Receiver.symbol( (incl. fully-qualified), an import of
   Receiver.symbol / Receiver plus verified usage, a typed
   variable (x: Receiver / x = Receiver() then x.symbol(),
   or a bare symbol( inside Receiver's own scope when the
   symbol is private/internal. Comments and strings are
   stripped first; name-only matches never count.
4. Bypass scan: dominant background-entry patterns
   (viewModelScope.launch, scope.launch, .launch{/(,
   withContext(Dispatchers.IO/Default), async(, Thread(,
   executors, CoroutineScope(, GlobalScope, launch(Dispatchers.*),
   unrouted BackgroundWorkGate.awaitIdleStrict) fail unless a
   line-scoped allowlist entry {file, line_pattern, reason,
   expiry, reviewed} matches that exact line. Whole-file
   allowlists are rejected. noteBypass( call sites always fail.
5. Source-text tests: the full test body PLUS same-file
   helpers it calls (transitively) must not read source files
   (readText/readLines/Files.read*/File(...kt|src/main...)).
6. Dead PerformanceEngine lanes fail (unchanged).

Usage: wiring_proof_gate.py [repo] [--claims path]
       [--base git-ref] [--today YYYY-MM-DD]
Claims: <repo>/tools/wiring-claims.json
"""
import argparse
import datetime
import json
import os
import pathlib
import re
import subprocess
import sys

CATEGORIES = ("user-tapped", "playback", "alarm", "visible-ui", "routed-lane")


_SPECIAL = re.compile(r"//|/\*|\"\"\"|\"|'.")


def strip_comments_strings(text):
    """Blank Kotlin comments/strings/chars, preserving layout."""
    out = list(text)
    n = len(text)

    def blank(a, b):
        for k in range(a, min(b, n)):
            if out[k] != "\n":
                out[k] = " "

    i = 0
    while i < n:
        m = _SPECIAL.search(text, i)
        if not m:
            break
        i = m.start()
        tok = m.group(0)
        if tok == "//":
            j = text.find("\n", i)
            j = n if j < 0 else j
            blank(i, j)
            i = j
        elif tok == "/*":
            depth, j = 1, i + 2
            while j < n and depth:
                if text.startswith("/*", j):
                    depth += 1
                    j += 2
                elif text.startswith("*/", j):
                    depth -= 1
                    j += 2
                else:
                    j += 1
            blank(i, j)
            i = j
        elif tok == '\"\"\"':
            j = text.find('\"\"\"', i + 3)
            j = n if j < 0 else j + 3
            blank(i, j)
            i = j
        elif tok == '"':
            j = i + 1
            while j < n and text[j] not in '"\n':
                j += 2 if text[j] == "\\" else 1
            blank(i, min(j + 1, n))
            i = j + 1
        elif tok.startswith("'") and i + 2 < n and text[i + 2] == "'":
            blank(i, i + 3)
            i += 3
        else:
            i += 1
    return "".join(out)


_BODY_CACHE = {}


def extract_body(original, stripped, name):
    key = (id(original), name)
    if key in _BODY_CACHE:
        return _BODY_CACHE[key]
    result = _extract_body(original, stripped, name)
    _BODY_CACHE[key] = result
    return result


def _extract_body(original, stripped, name):
    """Full {..} body of fun name in original text, or None.

    Brace matching runs on stripped text so braces inside
    strings/comments cannot truncate the body. Expression
    bodies (fun name(...) = expr) return the rest of line(s)
    up to the next top-level declaration heuristic: the line.
    """
    m = re.search(r"\bfun\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?" + re.escape(name) + r"\s*\(", stripped)
    if not m:
        return None
    # Skip the parameter list.
    depth, j = 0, stripped.find("(", m.start())
    while j < len(stripped):
        depth += (stripped[j] == "(") - (stripped[j] == ")")
        j += 1
        if depth == 0:
            break
    brace = stripped.find("{", j)
    eq = stripped.find("=", j)
    nl = stripped.find("\n", j)
    # Expression body without a block: fun name(...) = expr.
    # But "= runBlocking { ... }" is a block body: use braces.
    if brace < 0 or (0 <= eq < brace and brace - eq > 80):
        # Expression body, possibly multiline: up to the next
        # declaration or the enclosing closing brace.
        nxt = re.search(r"\n[ ]{0,4}(?:private\s+|internal\s+|"
                        r"protected\s+)?(?:suspend\s+)?fun\s|\n\}",
                        stripped[m.start():])
        end = m.start() + nxt.start() if nxt else len(original)
        return original[m.start():end]
    depth, k = 0, brace
    while k < len(stripped):
        depth += (stripped[k] == "{") - (stripped[k] == "}")
        k += 1
        if depth == 0:
            return original[m.start():k]
    return original[m.start():]


def helper_bodies(original, stripped, body, seen=None):
    """Bodies of same-file functions called from body, transitive."""
    seen = set() if seen is None else seen
    chunks = []
    for name in sorted(set(re.findall(r"(?<![\w.])([a-z]\w*)\s*\(", body))):
        if name in seen:
            continue
        seen.add(name)
        helper = extract_body(original, stripped, name)
        if helper:
            chunks.append(helper)
            chunks.extend(helper_bodies(original, stripped, helper, seen))
    return chunks


SOURCE_READ = re.compile(
    r"\breadText\s*\(|\breadLines\s*\(|\breadBytes\s*\(|"
    r"Files\.read\w*\s*\(|getResourceAsStream\s*\(")
SOURCE_PATH = re.compile(r"\.kt\b|src/main|src\\main")


def is_source_text(chunk):
    return bool(SOURCE_READ.search(chunk) and SOURCE_PATH.search(chunk)) or bool(
        re.search(r"\bFile\s*\([^)]*(?:\.kt|src/main)", chunk))


BYPASS_PATTERNS = [
    ("viewModelScope.launch", re.compile(r"\bviewModelScope\.launch\b")),
    ("scope.launch", re.compile(r"\bscope\.launch\b")),
    (".launch", re.compile(r"\.launch\s*[({]")),
    ("withContext(IO/Default)",
     re.compile(r"\bwithContext\s*\(\s*(?:kotlinx\.coroutines\.)?Dispatchers\.(?:IO|Default)\b")),
    ("async", re.compile(r"(?<![\w.])async\s*[({]|\.async\s*[({]")),
    ("Thread", re.compile(r"\bThread\s*\(")),
    ("executors", re.compile(
        r"\bExecutors\.|\bThreadPoolExecutor\b|\bExecutorService\b|"
        r"\bnewFixedThreadPool\b|\bnewSingleThreadExecutor\b|\bnewCachedThreadPool\b")),
    ("CoroutineScope", re.compile(r"\bCoroutineScope\s*\(")),
    ("GlobalScope", re.compile(r"\bGlobalScope\b")),
    ("launch(Dispatchers.*)", re.compile(r"\blaunch\s*\(\s*(?:kotlinx\.coroutines\.)?Dispatchers\.")),
    ("gate-wait", re.compile(r"\.awaitIdleStrict\s*\(")),
]


def parse_date(value):
    try:
        return datetime.date.fromisoformat(str(value))
    except ValueError:
        return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("repo", nargs="?",
                    default="~/workspace/novastream-xtream-player")
    ap.add_argument("--claims")
    ap.add_argument("--base")
    ap.add_argument("--today", default=datetime.date.today().isoformat())
    args = ap.parse_args()
    repo = pathlib.Path(args.repo).expanduser().resolve()
    claims_path = pathlib.Path(args.claims) if args.claims else repo / "tools/wiring-claims.json"
    today = parse_date(args.today)
    fails, warns = [], []

    if today is None:
        print("WIRING GATE FAIL: bad --today"); return 1
    if not claims_path.exists():
        print(f"WIRING GATE FAIL: no claim map at {claims_path}"); return 1
    data = json.loads(claims_path.read_text())
    claims = data.get("claims", [])

    main_files = []
    for root, dirs, names in os.walk(repo):
        dirs[:] = [d for d in dirs if d not in ("build", ".git", "node_modules")]
        if "/src/main/" in root + "/":
            main_files += [pathlib.Path(root) / n for n in names
                           if n.endswith(".kt")]
    main_text, main_stripped, main_imports = {}, {}, {}
    for p in main_files:
        rel = str(p.relative_to(repo))
        main_text[rel] = p.read_text(errors="ignore")
        main_stripped[rel] = strip_comments_strings(main_text[rel])
        main_imports[rel] = re.findall(
            r"^\s*import\s+([\w.]+)", main_stripped[rel], re.M)

    def check_expiry(kind, label, entry):
        expiry = parse_date(entry.get("expiry", ""))
        if expiry is None:
            fails.append(f"{kind} {label}: missing/invalid expiry")
        elif expiry <= today:
            fails.append(f"{kind} {label}: expired {expiry} (today {today})")
        if not str(entry.get("reason", "")).strip():
            fails.append(f"{kind} {label}: missing reason")

    # ---- claims: fields, call sites, behaviour tests ----
    required = ["id", "user_action", "screen_path", "code_entry",
                "data_source", "visible_result", "failure_result",
                "behaviour_test", "test_file", "test_must_reference", "files"]
    covered = set()
    for c in claims:
        cid = c.get("id", "?")
        for f in required:
            if f in ("test_must_reference", "files"):
                if not isinstance(c.get(f), list) or not c[f]:
                    fails.append(f"{cid}: missing/empty {f}")
            elif not str(c.get(f, "")).strip():
                fails.append(f"{cid}: missing {f}")
        for rel in c.get("files", []) if isinstance(c.get("files"), list) else []:
            covered.add(rel)
            if not (repo / rel).exists():
                fails.append(f"{cid}: claim file does not exist: {rel}")

        entry = str(c.get("code_entry", ""))
        m = re.fullmatch(r"([A-Z]\w*)\.(\w+)", entry)
        if not m:
            fails.append(f"{cid}: code_entry '{entry}' is not Receiver.symbol")
            continue
        receiver, symbol = m.groups()

        sites = []
        def_rx = re.compile(r"\bfun\s+(?:[\w.]+\.)?" + re.escape(symbol) + r"\s*\(")
        qual_rx = re.compile(r"\b" + receiver + r"\." + symbol + r"\s*[(<]")
        bare_rx = re.compile(r"(?<![\w.])" + symbol + r"\s*[(<]")
        decl_rx = re.compile(r"\b(?:object|class)\s+" + receiver + r"\b")
        ext_rx = re.compile(r"\bfun\s+" + receiver + r"\.\w+\s*\(")
        inherit_rx = re.compile(r":\s*" + receiver + r"\s*\(")
        typed_decl_rx = re.compile(r"\b(\w+)\s*:\s*" + receiver + r"\b")
        typed_ctor_rx = re.compile(r"\b(\w+)\s*=\s*(?:[\w.]+\.)?" + receiver + r"\s*\(")
        for rel, text in main_stripped.items():
            if symbol not in text:
                continue
            imports = main_imports[rel]
            import_symbol = any(i.endswith(f".{receiver}.{symbol}") or
                                i.endswith(f".{symbol}") and receiver in i
                                for i in imports)
            import_receiver = any(i.endswith(f".{receiver}") for i in imports)
            declares_receiver = bool(decl_rx.search(text) or ext_rx.search(text)
                                     or inherit_rx.search(text))
            typed_vars = set(typed_decl_rx.findall(text))
            typed_vars |= set(typed_ctor_rx.findall(text))
            typed_rxs = [re.compile(r"\b" + re.escape(v) + r"(?:\?)?\."
                                    + symbol + r"\s*[(<]")
                         for v in typed_vars]
            for i, line in enumerate(text.splitlines(), 1):
                if def_rx.search(line):
                    continue  # definition, never a call site
                qualified = qual_rx.search(line)
                bare = bare_rx.search(line)
                typed = any(rx.search(line) for rx in typed_rxs)
                if (qualified or typed
                        or (bare and import_symbol)
                        # Bare inside Receiver's own declaring file
                        # is receiver-scoped usage (stronger than
                        # import-verified); name-only elsewhere fails.
                        or (bare and declares_receiver)
                        or (typed and import_receiver)):
                    sites.append(f"{rel}:{i}")
        for rel, text in main_stripped.items():
            for mm in re.finditer(r"\b" + receiver + r"\s*\.\s*" + symbol + r"\s*[(<]", text):
                site = f"{rel}:{text.count(chr(10), 0, mm.start()) + 1}"
                if site not in sites:
                    sites.append(site)
        if not sites:
            fails.append(f"{cid}: orphan code, no verified call site for {entry} "
                         "(name-only/comment/string matches do not count)")

        # Behaviour test: exact file, full body, tokens, no source-text.
        test_rel = str(c.get("test_file", ""))
        test_path = repo / test_rel
        if not test_path.exists():
            fails.append(f"{cid}: test_file does not exist: {test_rel}")
            continue
        original = test_path.read_text(errors="ignore")
        stripped = strip_comments_strings(original)
        body = extract_body(original, stripped, str(c.get("behaviour_test", "")))
        if body is None:
            fails.append(f"{cid}: behaviour test '{c.get('behaviour_test')}' "
                         f"not found in {test_rel}")
            continue
        for token in c.get("test_must_reference", []):
            if token not in body:
                fails.append(f"{cid}: test '{c.get('behaviour_test')}' body does "
                             f"not reference required token '{token}' "
                             "(claim/test mismatch)")
        chunks = [body] + helper_bodies(original, stripped, body)
        if any(is_source_text(chunk) for chunk in chunks):
            fails.append(f"{cid}: test '{c.get('behaviour_test')}' (or a "
                         "same-file helper it calls) reads source text, "
                         "not behaviour")
        print(f"claim {cid}: entry={entry} callsites={len(sites)} "
              f"test={test_rel} tokens={c.get('test_must_reference')}")

    # ---- coverage of changed main files ----
    exempt = {}
    for e in data.get("coverage_exempt", []):
        check_expiry("coverage_exempt", e.get("file", "?"), e)
        exempt[e.get("file", "")] = e
    base = args.base
    if base is None:
        probe = subprocess.run(["git", "-C", str(repo), "rev-parse",
                                "--verify", "-q", "HEAD~1"],
                               capture_output=True, text=True)
        base = "HEAD~1" if probe.returncode == 0 else None
    if base is None:
        warns.append("coverage skipped: no --base and no HEAD~1")
    else:
        diff = subprocess.run(["git", "-C", str(repo), "diff",
                               "--name-only", base],
                              capture_output=True, text=True)
        untracked = subprocess.run(
            ["git", "-C", str(repo), "ls-files", "--others",
             "--exclude-standard"], capture_output=True, text=True)
        if diff.returncode != 0:
            fails.append(f"coverage: git diff vs base '{base}' failed: "
                         f"{diff.stderr.strip()[:200]}")
            changed = []
        else:
            changed = sorted(set(diff.stdout.splitlines())
                             | set(untracked.stdout.splitlines()))
        changed_main = [f for f in changed
                        if "/src/main/" in f and f.endswith(".kt")]
        for rel in changed_main:
            if rel not in covered and rel not in exempt:
                fails.append(f"coverage: changed main file not covered by "
                             f"any claim files list or coverage_exempt: {rel}")
        print(f"coverage: base={base} changed_main={len(changed_main)} "
              f"claim_files={len(covered)} exempt={len(exempt)}")

    # ---- bypass scan (line-scoped allowlist only) ----
    allow = []
    for e in data.get("bypass_allowlist", []):
        label = f"{e.get('file', '?')} pattern={str(e.get('line_pattern', ''))[:60]}"
        if "line_pattern" not in e:
            fails.append(f"bypass_allowlist whole-file entry rejected: "
                         f"{e.get('file')} (line_pattern required)")
            continue
        check_expiry("bypass_allowlist", label, e)
        if e.get("reviewed") is not True:
            fails.append(f"bypass_allowlist {label}: reviewed must be true")
        reason = str(e.get("reason", ""))
        if not any(reason.startswith(cat + ":") for cat in CATEGORIES):
            fails.append(f"bypass_allowlist {label}: reason must start with "
                         f"a category {CATEGORIES}")
        pattern = str(e.get("line_pattern", ""))
        if len(pattern) < 8 or ".*" in pattern or pattern.strip() in (".+", "\\w+"):
            fails.append(f"bypass_allowlist {label}: line_pattern too generic")
            continue
        if not (repo / str(e.get("file", ""))).exists():
            fails.append(f"bypass_allowlist {label}: file does not exist")
            continue
        try:
            allow.append((e["file"], re.compile(pattern), e))
        except re.error as ex:
            fails.append(f"bypass_allowlist {label}: bad regex: {ex}")
    by_file = {}
    for f, rx, e in allow:
        by_file.setdefault(f, []).append((rx, e))
    used = set()
    bypass, allowed = [], 0
    for rel, text in main_stripped.items():
        if pathlib.Path(rel).name == "PerformanceEngine.kt":
            continue  # the routed lane itself; do-not-touch file
        for i, line in enumerate(text.splitlines(), 1):
            if not any(k in line for k in (
                    "launch", "async", "Thread", "withContext", "Scope",
                    "xecut", "awaitIdleStrict", "noteBypass")):
                continue
            if re.search(r"\bnoteBypass\s*\(", line) and "fun " not in line:
                bypass.append(f"{rel}:{i}: noteBypass call site - bypass must stay zero")
                continue
            hits = [name for name, rx in BYPASS_PATTERNS if rx.search(line)]
            if not hits:
                continue
            if re.search(r"\bfun\s+awaitIdleStrict\s*\(", line):
                continue  # gate definition, not a wait
            matched = False
            for rx, e in by_file.get(rel, []):
                if rx.search(line):
                    matched = True
                    used.add(id(e))  # all matches: substring
                    # patterns must not read as stale
            if matched:
                allowed += 1
            else:
                bypass.append(f"{rel}:{i}: [{','.join(hits)}] {line.strip()[:100]}")
    print(f"bypass scan: {allowed} line-allowlisted, {len(bypass)} unrouted, "
          f"{len(allow) - len(used)} stale allowlist entries")
    if len(allow) - len(used):
        warns.append(f"{len(allow) - len(used)} bypass_allowlist entries match "
                     "no current line (stale; prune at expiry review)")
    for b in bypass[:25]:
        print("  BYPASS", b)
    for b in bypass:
        fails.append(f"unrouted background entry: {b}")

    # ---- dead lanes ----
    lanes = set()
    for text in main_stripped.values():
        lanes |= set(re.findall(r"Lane\.(\w+)", text))
    lanes.discard("entries")
    engine = "".join(t for rel, t in main_stripped.items()
                     if pathlib.Path(rel).name == "PerformanceEngine.kt")
    m = re.search(r"enum class Lane.*?\n    \}", engine, re.S)
    declared = set(re.findall(r"^        (\w+)\(", m.group(0), re.M)) if m else set()
    print("PerformanceEngine lanes declared:", sorted(declared),
          "referenced:", sorted(lanes))
    for lane in sorted(declared - lanes):
        fails.append(f"dead lane: Lane.{lane} never referenced outside engine")

    for w in warns:
        print("WARN", w)
    if fails:
        print("WIRING GATE FAIL:")
        for f in fails:
            print(" -", f)
        return 1
    print(f"WIRING GATE PASS: {len(claims)} claims wired + behaviour-tested, "
          f"{allowed} bypass lines line-allowlisted (GT6 still proof)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
