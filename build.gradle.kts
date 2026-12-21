plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.ksp) apply false
}

// Track E: pin every resolved dependency version (transitives included)
// in per-project gradle.lockfile files. Default lock mode is used until
// the first CI-generated lockfiles are committed (see
// .github/scripts/verify-locks.sh and docs/track-e-ci-perf.md); once
// they are in git, any resolution drift fails the build, and the lock
// mode can be raised to LockMode.STRICT so a missing lockfile also fails.
allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }
}
