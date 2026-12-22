# Track E — CI hardening, Baseline Profile, performance guards

Scope: build/CI/test infrastructure only. Signing (stable keystore via
CI secrets), the in-app updater, versionCode/versionName, and app
behaviour are untouched.

## Gradle wrapper
- `gradlew`/`gradlew.bat`/`gradle/wrapper/` committed, pinned to
  Gradle 9.9.3 (same version CI previously installed ad hoc) with
  `distributionSha256Sum` in `gradle-wrapper.properties`.
- CI validates the wrapper jar (`gradle/actions/wrapper-validation`)
  and builds exclusively through `./gradlew`; `setup-gradle` no longer
  hardcodes a version, so local and CI Gradle cannot drift.

## Dependency locking
- `dependencyLocking { lockAllConfigurations() }` for all projects.
- `.github/scripts/verify-locks.sh` runs in CI before tests:
  - No lockfiles committed yet: bootstrap mode — warns, uploads the
    generated `gradle.lockfile` files as the `gradle-lockfiles`
    artifact, build proceeds. Commit those files once (review the
    resolved versions first).
  - Lockfiles committed: any resolution drift fails CI, including a
    brand-new lockfile from a new project/configuration.
- After the first lockfiles land, consider raising the lock mode to
  `LockMode.STRICT` in the root build file so a *missing* lockfile
  also fails. Not done yet: strict mode would fail every build until
  the bootstrap lockfiles are committed.
- Dependency *verification* (`gradle/verification-metadata.xml`,
  checksum/signature checking of downloaded artifacts) is not enabled
  yet: bootstrapping it safely needs a reviewed first generation in
  CI (`./gradlew --write-verification-metadata sha256 dependencies`)
  and the metadata diff eyeballed before it becomes a gate. Locking
  pins versions; verification would additionally pin bytes.

## Baseline Profile
- `androidx.baselineprofile` plugin (1.5.0) on `:app`, producer module
  `:baselineprofile` (`com.android.test`, Macrobenchmark
  `BaselineProfileRule`, Gradle Managed Device `pixel6Api35`).
- `androidx.profileinstaller` in the app so sideloaded/updater
  installs (no Play cloud delivery) install the bundled profile on
  first launch. Release builds already merge library profiles
  (Compose etc.) into `assets/dexopt/baseline.prof`; CI warns if that
  file is missing from the release APK.
- Generation is explicit, never automatic during `assembleRelease`
  (device requirement + double build + signed-APK risk):
  `./gradlew :app:generateBaselineProfile`, or the manual
  **Baseline Profile (manual)** workflow, which uploads the generated
  profile as an artifact. Review and commit
  `app/src/main/generated/baselineProfiles/` (`mergeIntoMain` +
  `saveInSrc` are set). No generated app profile is committed yet —
  that first generation still has to run on an emulator/device.
- Journey: cold start + first-screen scrolls, no account needed,
  `includeInStartupProfile = true` (also produces the startup profile
  R8 uses for dex layout).

## Instrumented/UI smoke tests
- `app/src/androidTest/.../LaunchSmokeTest.kt`: launch to RESUMED
  with Compose content attached, recreate keeps content, package
  identity/version stable. Bounded polling instead of Compose
  idle-waiting (infinite ambient animations would hang it), no
  assertions on visible copy, no account/network needed.
- CI job `instrumented` runs `:app:connectedDebugAndroidTest` on an
  API 35 emulator. Debug variant on purpose — instrumented tests must
  never need the stable signing key; release install/update-over
  stays covered by the existing `smoke` job.

## Compose UI regression tests (v1.2.214)
- `PanelAndNewBadgeUiTest` / `PromptSeekSettingsUiTest`
  (androidTest, Compose ui-test-junit4 pinned by the Compose BOM,
  ui-test-manifest debug-only): real composables with fake hoisted
  state in a blank activity — no account/server/network. Covers
  6-item bottom-panel rapid switching, NEW/NEW EP earn/precedence/
  clear-on-detail-entry/no-resurrect, catalog prompt Later/Refresh
  now, seek-badge side (-10 left, +10 right), and Settings group
  expand/collapse including Streamora Sync.
- Honest limits are documented in the test files: the prompt card
  is inline in NovaApp (decision table + real button row tested
  instead of extracting shipped UI), and the seek badge fixture
  sets only the one PlayerRefs field the composable reads.
- Runs in the existing `instrumented` CI job
  (`:app:connectedDebugAndroidTest`, API 35 emulator, animations
  disabled).

## Macrobenchmark (v1.2.214)
- `:macrobenchmark` (test-only, mirrors `:baselineprofile`
  variants): cold startup with/without Baseline Profile
  (`CompilationMode.None` vs `Partial(UseIfAvailable)`) and
  Movies scroll + panel-switch `FrameTimingMetric`, targeting
  `com.neo.novastream`.
- CI never requires a device for it: the manual
  **Macrobenchmark (manual compile)** workflow only assembles the
  module. Emulator timings are meaningless; real numbers need
  Mohammed's GT 6 via
  `./gradlew :macrobenchmark:connectedBenchmarkReleaseAndroidTest`
  with a logged-in catalog. The nonMinifiedRelease variant can
  run the scroll/panel journey seeded (baseline seed activity)
  as a smoke signal only.

## Performance guards
- `PerfGuardTest` (unit): smart search, filter+sort (all modes), and
  More-Like-This (`similarFast`) over 32,581 synthetic movies with
  generous bounds — catches order-of-magnitude regressions, not CI
  noise. Complements the existing `HomePerfTest`.
- CI APK size guard: size reported in the job summary every build,
  warning over 32 MiB, failure over 64 MiB.

## CI changes summary
- `permissions: contents: read`, per-ref concurrency (no cancel),
  job timeouts (build 45m, smoke 30m, instrumented 45m).
- New steps: wrapper validation, lockfile verification + artifact,
  APK size/profile guard. New job: instrumented. New manual workflow:
  baseline-profile generation.
- Unchanged: triggers (push to main + manual), SDK install, unit
  tests, lint, stable-keystore decode, release assembly, apksigner
  verification, APK upload, emulator smoke script.
