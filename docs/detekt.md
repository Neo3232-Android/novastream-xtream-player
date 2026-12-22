# Detekt

Static analysis beyond Android Lint. Wired in the root
`build.gradle.kts` for every subproject: shared
`config/detekt/detekt.yml` layered on the default config
(`buildUponDefaultConfig`), one baseline per module at
`config/detekt/baseline-<module>.xml`.

## CI behaviour (bootstrap-safe)

`.github/workflows/android.yml` runs
`.github/scripts/detekt-ci.sh` after Lint:

1. While any baseline is still the empty skeleton, CI runs
   `./gradlew detektBaseline`, uploads the generated
   baselines + reports as the `detekt-baselines` artifact,
   warns, and passes.
2. A human downloads that artifact, reviews every
   suppressed issue, and commits
   `config/detekt/baseline-*.xml`.
3. From then on CI runs `./gradlew detekt` and fails on any
   new finding not in a baseline.

## Regenerating baselines locally

```sh
./gradlew detektBaseline
git diff config/detekt/        # review every entry
git add config/detekt/baseline-*.xml
```

Only regenerate when intentionally accepting pre-existing
findings (e.g. after a large verbatim file move). Never
hand-edit a baseline to silence a new finding — fix the code
or suppress at the site with a reason.

## Lockfiles

Adding the detekt plugin adds detekt configurations, so the
per-project `gradle.lockfile` files must be regenerated
(`--write-locks`, see `.github/scripts/verify-locks.sh`) in
the same run that first executes detekt; until then lock
verification covers the pre-detekt configurations only.
