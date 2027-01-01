# Cloudflare plan (exact, safe) — status 2027-01-01 — approved and executed safe subset

Connector check this phase: Cloudflare connector `status` =
`connected` (read-only check only). Mohammed approved live changes 2027-01-01. Executed: streamora-edge Worker (/health, /update.json mirror, allowlisted public metadata cache, rate limits); relay + encrypted sync vault were already live with /health. TMDB/IMDb/YouTube metadata caching NOT done: upstream terms blocker in section 4.
Any deploy, DNS, Worker, KV/R2/D1, rate-limit rule, or secret
change below needs Mohammed's explicit approval first, naming
the resource and effect. That approval is the current blocker
for every "proposed" item; nothing here is deployed by this doc.

## Hard rules (all items)

- No credentials, Xtream logins, stream URLs, or provider data
  ever reach Cloudflare. No stream proxying, ever.
- No API tokens/secrets in the APK. Anything the app calls must
  be safe unauthenticated, or authenticated by a per-user
  secret the user owns (sync vault key derived on-device).
- Room codes, titles, and chat never leave the device in clear:
  relay sees `sha256(room code)` + AES-GCM ciphertext only.
- Every Cloudflare path has a non-Cloudflare fallback that
  already works today; Cloudflare is an accelerator, never a
  single point of failure.
- Free-plan fit first; alert before any paid usage. Rate-limit
  at the edge so abuse cannot burn the free allowance.

## 1. Watch Together relay — LIVE, keep as-is

- Worker + one Durable Object per hashed room, WebSocket
  hibernation, no storage:
  `wss://streamora-watch.dealhunt-gdh.workers.dev/v1/room/<sha256>`
  (source: `watch-together-relay/cloudflare/`).
- Caps already enforced: 32 sockets/room, 12,288-char frames,
  per-socket token bucket (burst 30, refill 10/s).
- Fallback: public MQTT-over-WebSocket broker, both transports
  at once; duplicate delivery dropped by per-member seq.
- Proposed (needs approval): add `GET /health` uptime check to
  a free external monitor; no code change to the relay itself.

## 2. Sync vault — proposed, approval + design review first

- Purpose: cross-device sync (favorites/continue/resume —
  never downloads, never credentials) without a server that
  can read it.
- Shape: Worker + KV (or D1) storing one opaque blob per
  vault id. Blob is AES-GCM encrypted on-device with a key
  derived from a user-held sync code (PBKDF2/Argon2id);
  vault id = hash of the sync code, so the Worker stores
  ciphertext under a hash and learns nothing else.
- Auth: possession of the sync code (write token = HMAC of
  vault id with a second derived key, sent as header, never
  stored server-side in clear — store its hash).
- Limits: blob ≤ 256 KB, writes ≤ 60/hour/vault, TTL refresh
  on write, `Cache-Control: no-store`.
- Fallback: current sync path stays; vault is opt-in.
- Blocker: needs Mohammed's approval to create the Worker/KV
  namespace and a decision on sync-code UX before any code.

## 3. Update manifest mirror — proposed, approval first

- Today: static `update.json` from GitHub
  (`raw.githubusercontent.com/Neo3232-Android/streamora-downloads/main/update.json`),
  GitHub API fallback, no token in APK.
- Proposed: mirror the same signed/validated manifest at
  `https://<worker>/update.json` (Worker fetches GitHub raw
  with 60s edge cache, or R2 object uploaded by the ship
  script). App order stays: GitHub manifest first, mirror
  second, GitHub API last — or mirror first only after it
  proves identical bytes. Manifest content is public; APK
  download URL inside it still points at GitHub releases.
- Safety: app keeps validating version/URL shape exactly as
  today; a compromised mirror cannot inject a non-GitHub
  APK URL (existing `Updater` host checks).
- Blocker: approval to create the Worker/route; ship script
  change reviewed separately. No APK change needed for the
  mirror to exist; app-side ordering is its own batch.

## 4. Public metadata cache — proposed, approval first

- Purpose: cache only public, non-personal metadata
  responses (e.g. ratings/poster lookups the app already
  makes to public APIs) at the edge to cut latency/quota.
- Shape: Worker cache-aside with strict allowlist of
  upstream hosts/paths, query normalization, TTL 1h–24h by
  type, no cookies/auth headers forwarded or stored, no
  user identifiers in cache keys.
- Never cached: anything with credentials, stream URLs,
  account data, or per-user responses.
- Fallback: app calls upstream directly on any mirror error.
- Blocker: approval + upstream terms check per source
  (TMDB/IMDb licensing rules already constrain this; the
  commercial-plan note stands — no TMDB commercial use).

## 5. Health + rate limiting — proposed, approval first

- `GET /health` on each Worker: static `{"ok":true}` +
  version, no-store, no dependency checks that leak config.
- Edge rate limits (free-plan WAF/rate-limiting rules or
  in-Worker token buckets like the relay's): per-IP caps on
  manifest/metadata, per-vault caps on sync, room caps as
  today. 429 + `Retry-After`; app already backs off with
  jitter (`WatchTogether.reconnectBackoffMs`).
- Alerting: free uptime monitor on `/health` only.

## Explicitly not doing

- No stream/media proxy, no credential relay, no login
  service, no analytics/beaconing, no tokens in APK, no
  storing room codes/titles/chat, no paid plan without
  Mohammed's explicit go-ahead.
