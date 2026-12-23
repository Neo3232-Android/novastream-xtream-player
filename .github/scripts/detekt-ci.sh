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

# Reviewed regeneration (structure batch): set
# DETEKT_REGENERATE=1 in the workflow for ONE run after
# verbatim file moves change baseline IDs; download the
# detekt-baselines artifact, review the diff + counts,
# commit, then remove the env. Never leave it on.
if [ "${DETEKT_REGENERATE:-}" = "1" ]; then
  echo "::warning::regenerating detekt baselines for review"
  ./gradlew detektBaseline --stacktrace
  exit 0
fi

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

# Forbid-growth (structure batch): the TOTAL baseline
# count may only shrink. Verbatim file moves shift IDs
# between modules, so per-module counts are printed for
# review and the total in baseline-counts.txt is the gate.
# Regenerating to absorb new findings fails here unless
# the total still shrinks in the same reviewed change.
counts_file=config/detekt/baseline-counts.txt
if [ ! -f "$counts_file" ]; then
  echo "::error::missing $counts_file (detekt baseline ceilings)"
  exit 1
fi
ceiling=$(awk '$1=="TOTAL"{print $2}' "$counts_file")
total=0
for baseline in "${baselines[@]}"; do
  actual=$(grep -c '<ID>' "$baseline" || true)
  echo "detekt baseline $(basename "$baseline"): $actual"
  total=$((total + actual))
done
echo "detekt baseline TOTAL: $total (ceiling $ceiling)"
if [ "$total" -gt "$ceiling" ]; then
  echo "::error::detekt baseline grew: total $total > ceiling $ceiling"
  exit 1
fi

./gradlew detekt --stacktrace
