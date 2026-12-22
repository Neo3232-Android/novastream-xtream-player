#!/usr/bin/env bash
# Detekt CI gate (integration K), bootstrap-safe like
# verify-locks.sh:
#
#  - While any per-module baseline in config/detekt/ is still
#    the empty skeleton, generate real baselines with
#    ./gradlew detektBaseline, leave them in the working tree
#    for the workflow to upload as the detekt-baselines
#    artifact, warn, and pass. A human reviews that artifact,
#    commits the baselines, and only then does the gate bite
#    -- otherwise the first run buries real findings under
#    pre-existing ones in AppViewModel/Screens.
#  - Once every baseline has real content, run
#    ./gradlew detekt and fail on any new finding.
#
# Local regeneration (dev machine or CI artifact):
#   ./gradlew detektBaseline
#   git diff config/detekt/   # review every suppressed issue
#   git add config/detekt/baseline-*.xml
# Never hand-edit a baseline to silence a new finding; fix
# the code or suppress at the site with a reason.
set -euo pipefail

shopt -s nullglob
baselines=(config/detekt/baseline-*.xml)
if [ "${#baselines[@]}" -eq 0 ]; then
  echo "::error::no detekt baselines in config/detekt/"
  exit 1
fi

empty=0
for baseline in "${baselines[@]}"; do
  # Skeleton = no <ID> entries under CurrentIssues.
  if ! grep -q '<ID>' "$baseline"; then
    echo "detekt baseline still empty: $baseline"
    empty=1
  fi
done

if [ "$empty" -eq 1 ]; then
  echo "::warning::detekt baselines not committed yet;" \
    "generating them for review (detekt-baselines artifact)." \
    "Review, commit config/detekt/baseline-*.xml, and the" \
    "next run enforces ./gradlew detekt."
  ./gradlew detektBaseline --stacktrace
  exit 0
fi

./gradlew detekt --stacktrace
