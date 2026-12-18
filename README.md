# Streamora

A native Android IPTV player for **Xtream Codes** accounts and **M3U playlists**,
built with Kotlin and Jetpack Compose (Material 3), Media3 ExoPlayer, Coil and OkHttp.

> **Player only.** Streamora includes **no content, no playlists, no servers and
> no credentials**. You add your own Xtream Codes account (server, username,
> password) or your own M3U playlist URL — bring your own subscription.

## Features

- **Profiles** — multiple Xtream Codes profiles plus M3U playlist profiles;
  add / edit / delete / switch, test connection before saving, account status,
  expiry date and connection limits. Passwords are encrypted at rest with an
  Android Keystore AES-GCM key and are never logged or exported.
- **Xtream API** — live / movies / series categories and streams, movie and
  series details (plot, cast, director, genre, rating, trailer), seasons and
  episodes, short EPG (now/next), full programme guide, and catch-up
  (timeshift) playback for archive channels. Tolerant parsing for messy
  server JSON (numbers as strings, nulls, HTML error pages).
- **Browse** — premium cinematic design: near-black surfaces, ambient
  violet/magenta/cyan glows, glassmorphism cards and floating glass
  navigation, gradient hero carousel, poster art with rating badges, and
  bouncy spring animations (can be turned off in Settings). Home dashboard
  (hero, account card, counts, continue watching, favorites, recently
  watched), category chips,
  grid/list toggle, global search, sorting (name / recently added / rating),
  offline catalog cache with refresh, skeleton loading, empty/error states
  with retry.
- **Player (Media3 ExoPlayer, HLS + DASH + MPEG-TS)** — custom Compose
  controls with spring fade/slide, play/pause, ±10s seek, double-tap seek,
  progress bar with resume, live badge, channel zapping, next/previous
  episode, playback speed, aspect ratio (fit/fill/zoom), picture-in-picture
  (button + auto on leave), controls lock, swipe brightness/volume, audio &
  subtitle track picker, stream info, external player, keep-screen-on,
  buffer profiles and user-agent presets.
- **Downloads** — download movies/episodes via Android DownloadManager with
  notifications; downloads screen to play or delete.
- **Viewer profiles** — who's-watching profiles under each server
  profile (avatar, name, Kids/Teen/Adult maturity), each with its own
  My List, history, continue watching, taste signals and settings subset
  (accent, grid, subtitles/audio language, Home rows, My List prefs).
  Existing data migrates to a default "Main" viewer untouched; backups
  include viewer profiles and taste.
- **Favorites, history, continue watching** — persisted per viewer.
- **Parental control** — adult categories/channels hidden behind an optional
  4-digit PIN.
- **Settings** — theme (system/dark/light), accent colors, dynamic color,
  bouncy animations toggle, grid density, start section, live stream format
  (HLS/TS), buffer profile, user-agent presets + custom, auto-PiP,
  keep-screen-on, clear cache/history/favorites, backup export/import as JSON
  via the Storage Access Framework (**passwords and credential-bearing URL
  parameters are excluded/redacted from backups**).
- **Adaptive layout** — bottom navigation on phones, navigation rail on wide
  / TV widths, focusable cards for D-pad, adaptive app icon, splash theme.

## Tech

| Piece | Version |
|---|---|
| Kotlin | 2.5.0 |
| Android Gradle Plugin | 9.5.3 |
| Gradle | 9.9.3 |
| Compose BOM | 2026.12.00 |
| Media3 | 1.11.1 |
| Coil | 3.7.0 |
| OkHttp | 5.5.1 |
| compileSdk / targetSdk | 37 |
| minSdk | 26 |
| JDK | 17 |

## Build

```bash
# Requires JDK 17 and the Android SDK (platform 37).
gradle :app:testDebugUnitTest :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

CI (GitHub Actions) runs unit tests, lint and `assembleDebug` on every push
and uploads the APK as a build artifact.

## Signing

Every shipped APK is signed with ONE stable key (alias `streamora`), stored
only as GitHub Actions secrets (`STREAMORA_KEYSTORE_BASE64`,
`STREAMORA_KEYSTORE_PASSWORD`, `STREAMORA_KEY_ALIAS`,
`STREAMORA_KEY_PASSWORD`) — never committed to this repo. CI refuses to
build if the secret is missing, so updates always install over the previous
version.

Signing certificate SHA-256 fingerprint:

```
18:B1:89:FE:5A:7D:5D:2A:45:8C:CA:2F:5A:DC:8D:61:CE:93:A0:EA:2D:0C:37:88:A0:1D:9F:C1:69:66:08:B7
```

(Before v1.2.7 each CI build used a throwaway debug key, so updates failed
with "package appears to be invalid"; v1.2.7 requires one final uninstall
of the old app, after which all updates install normally.)

## Notes

- **Cleartext HTTP:** many user-provided Xtream Codes servers are plain HTTP,
  so the app permits cleartext traffic (`network_security_config.xml`). This
  only affects the server *you* enter. Prefer an HTTPS server when your
  provider offers one.
- Credentials are only ever sent to the server you entered, are stored
  encrypted, and are never written to logs or backups.
- Streamora does not provide, host or link to any streams or subscriptions.
