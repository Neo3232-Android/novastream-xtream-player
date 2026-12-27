#!/usr/bin/env bash
# Preflight before push (Mohammed, 2026-12-25): run the exact
# checks that kept failing CI, locally, in seconds -- as
# warnings where they are style/guard noise, hard failures only
# for real breakage. Honest limit: this VM cannot compile
# Android (no SDK/Gradle daemon loopback), so compile/unit/lint
# proof still comes from the one CI run; everything below is
# what can be proven before spending that run.
set -uo pipefail
cd "$(dirname "$0")/../.." || exit 1
fail=0
warn() { echo "WARN: $*"; }
err() { echo "FAIL: $*"; fail=1; }

echo "== diff audit =="
git diff --stat HEAD 2>/dev/null | tail -5
git status --short | head -20

echo "== version bump =="
grep -E 'versionCode|versionName' app/build.gradle.kts | head -2

echo "== dead L10n keys (the f3f6ad1 failure) =="
python3 - <<'PY'
import pathlib, re, sys
root = pathlib.Path('.')
l10n = (root/'ui/src/main/java/com/neo/novastream/ui/L10n.kt').read_text()
keys = re.findall(r'^\s*"((?:[^"\\]|\\.)*)" to ', l10n, re.M)
literals = set()
for f in root.rglob('*.kt'):
    if '/build/' in str(f) or f.name == 'L10n.kt':
        continue
    if 'src/main' not in str(f):
        continue
    src = f.read_text(errors='ignore')
    literals.update(re.findall(r'"((?:[^"\\\n]|\\.)*)"', src))
    for a, b in re.findall(r'"((?:[^"\\\n]|\\.)*)"\s*\+\s*\n?\s*"((?:[^"\\\n]|\\.)*)"', src):
        literals.add(a + b)
# Only warn on keys added in the last commit range if possible.
import subprocess
try:
    added = subprocess.run(
        ['git', 'diff', 'HEAD~1', 'HEAD', '--',
         'ui/src/main/java/com/neo/novastream/ui/L10n.kt'],
        capture_output=True, text=True, timeout=10,
    ).stdout
    new_keys = re.findall(r'^\+\s*"((?:[^"\\]|\\.)*)" to ', added, re.M)
except Exception:
    new_keys = []
dead = [k for k in new_keys if k not in literals]
for k in dead:
    print(f"WARN: new L10n key not found as literal: {k}")
if not dead:
    print("new L10n keys all used as literals")
PY

echo "== detekt shape warnings (never block) =="
python3 - <<'PY'
import pathlib, re
import subprocess
changed = subprocess.run(
    ['git', 'diff', '--name-only', 'HEAD'],
    capture_output=True, text=True,
).stdout.splitlines()
changed += subprocess.run(
    ['git', 'ls-files', '--others', '--exclude-standard'],
    capture_output=True, text=True,
).stdout.splitlines()
for name in changed:
    f = pathlib.Path(name)
    if f.suffix != '.kt' or 'src/main' not in str(f) or not f.exists():
        continue
    src = f.read_text(errors='ignore')
    funcs = len(re.findall(r'^\s*(?:private |internal )?fun ', src, re.M))
    if funcs > 11:
        print(f"WARN: {f} has {funcs} functions (detekt warns)")
PY

echo "== forbidden patterns =="
if grep -RIn 'UPDATE_PACKAGES_WITHOUT_USER_ACTION' app/src/main feature --include='*.kt' --include='*.xml' | grep -v 'never\|Never\|removed\|Removed\|No UPDATE\|<!--'; then
  err "silent-install permission present"
fi
if grep -RIn 'versionName = "1.2.' app/build.gradle.kts >/dev/null; then
  echo "version present"
else
  err "versionName missing"
fi

echo "== gradle brace balance =="
python3 - <<'PYEOF'
import pathlib, re, sys
for name in ['app/build.gradle.kts', 'build.gradle.kts']:
    src = pathlib.Path(name).read_text()
    src = re.sub(r'"(?:[^"\\]|\\.)*"', '""', src)
    src = re.sub(r'//.*', '', src)
    bal = src.count('{') - src.count('}')
    print(name, 'brace balance', bal)
    if bal != 0:
        sys.exit(1)
PYEOF
[ $? -ne 0 ] && err "gradle brace imbalance"
# b3460e3 lesson: total brace balance was 0 yet packaging{} sat
# OUTSIDE android{} (misplaced brace). Check block order/indent.
python3 - <<'PYEOF'
import pathlib, sys
lines = pathlib.Path('app/build.gradle.kts').read_text().splitlines()
def find(text):
    return next((i for i, l in enumerate(lines) if text in l), -1)
bf, pk, guard = find('buildFeatures {'), find('packaging {'), find('val guardTestClasses')
ok = 0 <= bf < pk and lines[pk].startswith('    packaging')
if guard != -1:
    ok = ok and pk < guard
print('android block order ok' if ok else 'FAIL: packaging outside android block')
sys.exit(0 if ok else 1)
PYEOF
[ $? -ne 0 ] && err "packaging block outside android block"

echo "== workflow yaml =="
python3 - <<'PY' || err "workflow yaml invalid"
import glob, sys
try:
    import yaml
except ImportError:
    # CI runners may lack PyYAML; the workflow parser itself is
    # the backstop there. Locally this check still runs.
    print("WARN: PyYAML unavailable, workflow yaml not parsed")
    sys.exit(0)
for name in sorted(glob.glob(".github/workflows/*.yml")):
    yaml.safe_load(open(name))
    print("yaml ok:", name)
PY

echo "== prevention checks (syntax/regex/guards/imports/API/version) =="
python3 .github/scripts/preflight_checks.py || err "prevention checks failed"
python3 .github/scripts/preflight_checks.py --self-test >/tmp/preflight-selftest.log 2>&1 \
  && echo "preflight self-test ok (seeded bad examples caught)" \
  || { cat /tmp/preflight-selftest.log; err "preflight self-test failed"; }

if [ "$fail" -ne 0 ]; then
  echo "PREFLIGHT FAILED"
  exit 1
fi
echo "PREFLIGHT OK (warnings above do not block)"
