# Quality tools (v1.2.233)

Four checks added on Mohammed's order, report-only first where
false failures are a risk. None touches design or Animation v2;
all are test/CI-side only.

1. **Roborazzi screenshot diff** (landed with the v1.2.232
   structure batch): JVM renders of button/chip states (EN,
   Arabic RTL, 160% font) vs committed goldens in
   `ui/src/test/snapshots`. Enforced in CI
   (`:ui:verifyRoborazziDebug`) after passing there. Re-record
   deliberately with `:ui:recordRoborazziDebug` and review the
   image diff before committing new goldens.
2. **Dependency Guard** (Dropbox plugin 0.5.0, `:app`):
   baseline of `releaseRuntimeClasspath` in `app/dependencies/`.
   Bootstrap run generates it; once committed, CI fails on any
   unexpected dependency/version change until a human runs
   `:app:dependencyGuardBaseline` and reviews the diff.
   Gradle lockfiles still pin every configuration.
3. **APK size analyzer** (`.github/scripts/apk-size-report.py`):
   category (dex, lib per ABI, res, assets, resources.arsc) +
   top-file breakdown vs `config/apk-size-baseline.json`,
   written to the CI job summary. Report-only: growth over
   512 KiB and 3% warns, never blocks. The hard 64 MiB ceiling
   in the size guard still fails gross bloat. Update the
   baseline deliberately when a size change is intended.
4. **K-Gene mutation testing** (Infinum 0.2.0, `:app`): inert
   unless run with `-Pkgene`; normal builds/releases are never
   mutated. Manual workflow only
   (`.github/workflows/mutation.yml`), never per build and
   never scheduled (a schedule would burn private minutes).
   Report-only: surviving mutants are weak-test findings to
   triage. Run occasionally while the repo is public for CI.
