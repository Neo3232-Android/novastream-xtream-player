/**
 * Streamora edge accelerator. Public data only:
 * - /update.json mirrors the public GitHub update manifest.
 * - /v1/meta/* caches allowlisted public metadata (Wikidata,
 *   Wikipedia, TVmaze). No credentials, cookies, auth headers,
 *   provider data, stream URLs, or per-user data ever pass here.
 * Every app path keeps a direct/GitHub fallback.
 */
const MANIFEST_UPSTREAM =
  "https://raw.githubusercontent.com/Neo3232-Android/streamora-downloads/main/update.json";
const SENSITIVE_PARAMS = new Set([
  "token", "access_token", "api_key", "apikey", "password", "passwd",
  "username", "user", "auth", "authorization", "cookie", "session",
  "secret", "key",
]);
const buckets = new Map();

export function rateAllowed(key, limit, nowMs = Date.now()) {
  const windowMs = 60_000;
  const cur = buckets.get(key);
  if (!cur || nowMs - cur.start >= windowMs) {
    buckets.set(key, { start: nowMs, count: 1 });
    if (buckets.size > 4096) buckets.clear();
    return true;
  }
  cur.count += 1;
  return cur.count <= limit;
}

export function metaUpstream(pathname, searchParams) {
  for (const k of searchParams.keys()) {
    if (SENSITIVE_PARAMS.has(k.toLowerCase())) return null;
  }
  const sorted = new URLSearchParams(
    [...searchParams.entries()].sort(([a], [b]) => a.localeCompare(b)),
  );
  const qs = sorted.toString() ? `?${sorted}` : "";
  if (pathname === "/v1/meta/wikidata/w/api.php")
    return `https://www.wikidata.org/w/api.php${qs}`;
  if (pathname === "/v1/meta/wikipedia/w/api.php")
    return `https://en.wikipedia.org/w/api.php${qs}`;
  const tv = pathname.match(
    /^\/v1\/meta\/tvmaze\/(search\/people|lookup\/shows|singlesearch\/shows|shows\/\d+(?:\/cast)?|episodes\/\d+)$/,
  );
  if (tv) return `https://api.tvmaze.com/${tv[1]}${qs}`;
  return null;
}

function json(body, status = 200, extra = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
      ...extra,
    },
  });
}

async function cachedFetch(request, upstream, ttl, validate) {
  const cache = caches.default;
  const cacheKey = new Request(upstream, { method: "GET" });
  const hit = await cache.match(cacheKey);
  if (hit) {
    const r = new Response(request.method === "HEAD" ? null : hit.body, hit);
    r.headers.set("x-streamora-edge", "hit");
    return r;
  }
  const res = await fetch(upstream, {
    headers: {
      accept: "application/json",
      "user-agent":
        "StreamoraEdge/1 (public metadata cache; https://github.com/Neo3232-Android/streamora-downloads)",
    },
    cf: { cacheTtl: ttl, cacheEverything: true },
  });
  if (!res.ok) return json({ error: "upstream unavailable" }, 502);
  const body = await res.text();
  if (body.length > 1_048_576 || (validate && !validate(body)))
    return json({ error: "upstream invalid" }, 502);
  const out = new Response(request.method === "HEAD" ? null : body, {
    status: 200,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": `public, max-age=${ttl}`,
      "x-content-type-options": "nosniff",
      "x-streamora-edge": "miss",
    },
  });
  await cache.put(cacheKey, out.clone());
  return out;
}

export default {
  async fetch(request) {
    const url = new URL(request.url);
    if (request.method !== "GET" && request.method !== "HEAD")
      return json({ error: "method not allowed" }, 405);
    if (url.pathname === "/health")
      return json({ ok: true, service: "streamora-edge", version: 1 });
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    const isUpdate = url.pathname === "/update.json";
    const upstream = isUpdate
      ? MANIFEST_UPSTREAM
      : metaUpstream(url.pathname, url.searchParams);
    if (!upstream) return json({ error: "not found" }, 404);
    if (!rateAllowed(`${isUpdate ? "u" : "m"}:${ip}`, isUpdate ? 60 : 180))
      return json({ error: "rate limited" }, 429, { "retry-after": "60" });
    try {
      return await cachedFetch(request, upstream, isUpdate ? 60 : 21600, (b) => {
        const parsed = JSON.parse(b);
        return !isUpdate || Array.isArray(parsed.releases);
      });
    } catch {
      return json({ error: "upstream unavailable" }, 502);
    }
  },
};
