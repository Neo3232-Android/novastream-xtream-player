# K-Gene equivalent mutants (documented, not suppressed)

K-Gene 0.2.0 has no per-mutant ignore. Its only exclusions
(`excludeFunctions`, `excludeCalls`, `excludeAnnotations`) would
hide every mutant in a whole function, which would also hide real
findings, so they are deliberately not used for these. The seven
survivors below are equivalent: no input can tell the mutated code
apart from the original, so no behavioral test can kill them. They
stay in the covered-code score as known noise. If a line changes,
re-triage its entry here.

Baseline: v1.2.235 run — 19 survivors, 96.2% covered score.
Twelve were killable and are pinned by `MutationRemainingTest`
(clock boundaries via injected `nowMs`, duplicate viewer ids,
slice `equals`, multi-view slot-0 swap, exact pinned-items cap,
oldest-default eviction). These seven remain:

1. `MultiViewScreen.kt` `swap(existing, index)` — swap arguments.
   `MultiViewState.swap` is symmetric; argument order cannot
   change the result.
2. `MultiViewScreen.kt` `swap(landed, index)` — swap arguments.
   Same symmetric swap.
3. `MultiViewScreen.kt` `landed >= 0 && landed != index` → `||`.
   `open()` always lands the channel (`landed >= 0`) or throws on
   a blank id before this point, so the only differing case is
   `landed == index`, where the mutant swaps a slot with itself
   and focuses it — identical state and audio.
4. `Screens.kt` `BrowseResultCache.clear()` —
   `insertionOrder.clear()` removed. Stale order keys are skipped
   as victims (missing entry reads as evictable, removal is a
   no-op) until real entries are reached; final cache contents
   are identical in every path.
5. `Screens.kt` `BrowseResultCache.put()` —
   `stale.forEach { entries.remove(it) }` removed. Unreachable
   non-empty: `put` returns early for a foreign generation, and
   `evictStale`/`clear` already drop other generations under the
   same lock, so `stale` is always empty here. Defensive code.
6. `SettingsSync.kt` `bridgeDevicesText` — `names.first()` →
   `last()`. The branch only runs when `names.size == 1`, where
   first and last are the same element.
7. `SettingsSync.kt` `settingsGroupVisible` — `query.trim()`
   dropped. The query is split on whitespace and each token is
   substring-matched; leading/trailing whitespace only adds empty
   tokens, and the empty string is a substring of every keyword
   string, so visibility is unchanged (blank query included).
