#!/usr/bin/env bash
# Track E: Gradle dependency-lock verification.
#
# Regenerates lock state from the current build files and compares it
# with what is committed:
#  - Lockfiles committed: any drift (new/changed transitive version)
#    FAILS the build. Fix by running the same command locally,
#    reviewing the lockfile diff, and committing it with the change
#    that caused it.
#  - No lockfiles committed yet (bootstrap): warn loudly and leave the
#    generated files in the workspace so CI can upload them as the
#    "gradle-lockfiles" artifact. Commit those files once; from then
#    on this script enforces them automatically. Bootstrap is a
#    warning, not a failure, so enabling locking can never break the
#    signed release build before the first lockfiles land.
set -euo pipefail

tracked="$(git ls-files -- 'gradle.lockfile' '*/gradle.lockfile' \
  'buildscript-gradle.lockfile' '*/buildscript-gradle.lockfile' || true)"

# NB: bare `dependencies` only resolves the root project; name every
# subproject so app + baselineprofile configurations are locked too.
./gradlew dependencies :app:dependencies :core:dependencies :data:dependencies :ui:dependencies :feature:catalog:dependencies :feature:detail:dependencies :feature:player:dependencies :feature:sync:dependencies :baselineprofile:dependencies :macrobenchmark:dependencies --write-locks --stacktrace > /tmp/dependencies.log 2>&1 || {
  echo "ERROR: dependency resolution failed; failure summary:"
  grep -A 15 "What went wrong" /tmp/dependencies.log | head -n 40 || true
  grep -E "^e: |error:" /tmp/dependencies.log | head -n 20 || true
  tail -n 40 /tmp/dependencies.log
  exit 1
}

if [ -z "$tracked" ]; then
  echo "::error::No Gradle lockfiles committed; lock enforcement cannot bootstrap silently (audit1 #46)."
  find . -name 'gradle.lockfile' -o -name 'buildscript-gradle.lockfile' | sort
  exit 1
fi

# Audit1 #46: committed gradle.lockfile drift BLOCKS. Buildscript
# lockfiles are not committed yet: they bootstrap-upload (warning)
# until a human commits them, after which the same drift check
# enforces them automatically (they join $tracked).
if ! git diff --exit-code -- 'gradle.lockfile' '*/gradle.lockfile'; then
  echo "ERROR: Gradle lockfiles drifted from the committed state."
  echo "Run ./gradlew dependencies :app:dependencies :core:dependencies :data:dependencies :ui:dependencies :feature:catalog:dependencies :feature:detail:dependencies :feature:player:dependencies :feature:sync:dependencies :baselineprofile:dependencies :macrobenchmark:dependencies --write-locks, review the diff, and commit it."
  exit 1
fi
if echo "$tracked" | grep -q 'buildscript-gradle.lockfile'; then
  if ! git diff --exit-code -- \
      'buildscript-gradle.lockfile' '*/buildscript-gradle.lockfile'; then
    echo "ERROR: buildscript lockfiles drifted from the committed state."
    exit 1
  fi
else
  echo "::warning::buildscript-gradle.lockfile not committed yet (bootstrap); generated files uploaded as gradle-lockfiles artifact for review/commit."
fi

# A newly added project can produce a brand-new gradle.lockfile
# that git diff above would not see: that blocks. Untracked
# buildscript lockfiles only warn until first committed (above).
untracked="$(git ls-files --others --exclude-standard -- \
  'gradle.lockfile' '*/gradle.lockfile' || true)"
if [ -n "$untracked" ]; then
  echo "ERROR: new uncommitted Gradle lockfiles generated:"
  echo "$untracked"
  exit 1
fi

echo "Gradle lockfiles match the committed state."
