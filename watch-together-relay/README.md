# Watch Together relay

Streamora rooms use two transports at once:

1. **Mohammed's Cloudflare relay** (`cloudflare/`) — a Worker plus one
   Durable Object per hashed room, WebSocket hibernation, no storage.
   Endpoint: `wss://streamora-watch.dealhunt-gdh.workers.dev/v1/room/<sha256>`
2. **Public MQTT-over-WebSocket broker** — fallback if Cloudflare is
   unreachable, and a bridge so older MQTT-only app versions still
   meet newer ones in the same room.

Payloads stay end-to-end AES-GCM encrypted with the room-code key on
both transports. Relays only see a hash of the room code and
ciphertext — never the code, title, chat, credentials, or stream
URLs. Duplicate delivery across transports is dropped by the room
guard's per-member sequence replay check.

## Deploy the Cloudflare relay

```sh
cd cloudflare
npm install
npm test
npx wrangler login   # Mohammed's Cloudflare account (Google sign-in)
npm run deploy
curl https://streamora-watch.dealhunt-gdh.workers.dev/health
```

Free-plan fit: SQLite-backed Durable Objects, hibernatable
WebSockets (idle rooms cost no duration), incoming WebSocket
messages billed 20:1 against the 100k requests/day free allowance.
The relay caps rooms at 32 sockets, frames at 12,288 chars, and
rate-limits each socket (burst 30, refill 10/s).
