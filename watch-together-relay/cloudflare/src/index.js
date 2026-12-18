/**
 * Streamora Watch Together relay.
 *
 * Privacy boundary: clients connect to /v1/room/<sha256(room code)>
 * and exchange AES-GCM ciphertext produced on-device. This Worker
 * never receives the room code, title, chat, credentials, or stream
 * URL, and it stores nothing. A Durable Object exists only to fan
 * messages out to the sockets currently in the same hashed room.
 */

import {
  MAX_FRAME_CHARS,
  MAX_MEMBERS,
  RATE_BURST,
  echoableCloseCode,
  roomIdFromPath,
  takeToken,
} from "./lib.js";

function json(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
      ...extraHeaders,
    },
  });
}

export class WatchRoom {
  constructor(ctx) {
    this.ctx = ctx;
    // Answer protocol pings at the edge without waking the object.
    this.ctx.setWebSocketAutoResponse(
      new WebSocketRequestResponsePair("ping", "pong"),
    );
  }

  async fetch(request) {
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
      return json({ error: "websocket required" }, 426);
    }
    // Only OPEN sockets count toward the cap: a socket mid-close
    // must not lock a reconnecting member out of its own room.
    const open = this.ctx.getWebSockets()
      .filter((peer) => peer.readyState === 1).length;
    if (open >= MAX_MEMBERS) {
      return json({ error: "room full" }, 429, { "retry-after": "5" });
    }

    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    server.serializeAttachment({
      tokens: RATE_BURST,
      updatedAtMs: Date.now(),
      violations: 0,
    });
    // Hibernation API: idle rooms do not burn Durable Object duration.
    this.ctx.acceptWebSocket(server);
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(socket, message) {
    if (typeof message !== "string") {
      socket.close(1003, "text frames only");
      return;
    }
    if (message === "ping") return; // auto-response normally handles it
    if (message.length === 0 || message.length > MAX_FRAME_CHARS) {
      socket.close(1009, "frame too large");
      return;
    }

    const attachment = socket.deserializeAttachment() ?? {
      tokens: RATE_BURST,
      updatedAtMs: Date.now(),
      violations: 0,
    };
    const result = takeToken(attachment, Date.now());
    const violations = result.allowed ? 0 : (attachment.violations ?? 0) + 1;
    socket.serializeAttachment({ ...result.state, violations });
    if (!result.allowed) {
      if (violations >= 20) socket.close(1008, "rate limit");
      return;
    }

    for (const peer of this.ctx.getWebSockets()) {
      if (peer === socket || peer.readyState !== 1) continue;
      try {
        peer.send(message);
      } catch {
        try { peer.close(1011, "send failed"); } catch { /* already gone */ }
      }
    }
  }

  async webSocketClose(socket, code, reason) {
    try {
      socket.close(echoableCloseCode(code), reason);
    } catch { /* already gone */ }
  }

  async webSocketError(socket) {
    try { socket.close(1011, "websocket error"); } catch { /* already gone */ }
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/health") {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return json({ error: "method not allowed" }, 405);
      }
      return json({ ok: true, service: "streamora-watch", version: 2 });
    }
    const roomId = roomIdFromPath(url.pathname);
    if (!roomId) return json({ error: "not found" }, 404);
    if (request.method !== "GET") {
      return json({ error: "method not allowed" }, 405);
    }
    try {
      const id = env.WATCH_ROOMS.idFromName(roomId);
      return await env.WATCH_ROOMS.get(id).fetch(request);
    } catch {
      // A Durable Object hiccup must read as "retry shortly", not
      // a bare 500: clients back off and the MQTT fallback holds
      // the room in the meantime. No internals leak in the body.
      return json({ error: "relay busy" }, 503, { "retry-after": "2" });
    }
  },
};
