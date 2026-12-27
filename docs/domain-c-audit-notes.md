# Domain C audit notes (v1.2.306 base)

Scope: audit1 #46–#49, audit2 #35 #36 #39 #42 #43 #46 #47 #48,
P3 bundle, deferred safe parts. Design, Animation v2 and the
exact visible updater flow are untouched.

## Giant files (audit1 #48)

AppViewModel (~4.1k), PlayerScreen (~4.0k), CatalogQuery
(~3.0k), HomeScreen (~2.6k) lines. No big-bang split: extraction
only where a domain was already being touched and the moved code
is self-contained — DebouncedPersist/DebouncedPersistLazy out of
AppViewModel (also fixes the audit2 #36 race), RecordingHeaders
into the data layer. Further splits should ride along with
future domain work in those files, one domain per build.

## Deferred, with reason

- Pairing-code/vault derivation: vaultId/writeToken are plain
  SHA-256 of a ~59-bit code and the key is PBKDF2. Strengthening
  derivation changes every existing vault id and must move in
  lockstep with the other platforms + reference client; it is a
  protocol migration, not a patch. Safe parts done: join already
  requires an existing vault (typo cannot create one), 16-char
  codes are accepted/formatted for forward compatibility, and
  the derived identity is cached so PBKDF2 runs once per code.
- EPG naive timezone: parseEpg now takes an explicit naive zone
  and honors explicit offsets (incl. Z/fractional). Plumbing the
  panel's server_info timezone through auth -> AccountInfo ->
  every EPG call site is the remaining step; default stays the
  device zone (same-zone provider), so nothing regresses.
- Watch Together host-claim redesign: first-claim pinning,
  signed messages, guest-cannot-promote and hashed successor
  election are in place. A stronger claim (host proof tied to
  room creation) is a protocol decision across platforms.
- Playback-cache validator: cache keys are versioned (vod2-)
  and bind a validator when one is known; Media3 DataSpec does
  not surface ETag/Last-Modified to the key factory, so wiring
  a live validator needs an upstream interceptor that records
  validators per URL — future work, key seam ready.
- Chromecast pending process death: pending cast/DLNA episode
  flags now expire (10 min) instead of living for the process.
  Persisting them needs the episode identity plumbed through
  the player nav; a bare boolean restored after death could
  hijack an unrelated episode change, so it stays deferred.

## CI gates (audit1 #46/#47, audit2 #46)

Blocking now: preflight job, dependency guard, committed
gradle.lockfile drift, relay node tests, unit tests, lint.
Still warning by Mohammed's rule (style/noise never blocks a
ship): guard source-text tests, Roborazzi, detekt, APK size
report, 16 KB alignment report (upstream FFmpeg binary).
Bootstrap-upload until a human commits them: buildscript
lockfiles, merged-manifest snapshot, Room schemas. Once
committed, each enforces automatically.

## Backup / D2D (audit2 #48)

allowBackup stays false. The DataStore file mixes profiles
(Keystore-encrypted credentials, untransferable) with user
lists, so device-to-device transfer would restore undecryptable
credentials. Enabling D2D safely needs the credential store
split from transferable user data first.
