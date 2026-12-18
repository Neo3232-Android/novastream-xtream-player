import test from "node:test";
import assert from "node:assert/strict";
import worker, { WatchRoom } from "../src/index.js";
import {
  MAX_FRAME_CHARS,
  RATE_BURST,
  echoableCloseCode,
  roomIdFromPath,
  takeToken,
} from "../src/lib.js";

const room = "a".repeat(64);

test("only hashed room paths are accepted", () => {
  assert.equal(roomIdFromPath(`/v1/room/${room}`), room);
  assert.equal(roomIdFromPath("/v1/room/ABCD-2345-EFGH"), null);
  assert.equal(roomIdFromPath(`/v1/room/${"A".repeat(64)}`), null);
  assert.equal(roomIdFromPath(`/v1/room/${room}/extra`), null);
});

test("rate limiter bursts then refills", () => {
  let state = { tokens: RATE_BURST, updatedAtMs: 0 };
  for (let i = 0; i < RATE_BURST; i++) {
    const result = takeToken(state, 0);
    assert.equal(result.allowed, true);
    state = result.state;
  }
  assert.equal(takeToken(state, 0).allowed, false);
  assert.equal(takeToken(state, 100).allowed, true);
});

test("health endpoint does not need a room", async () => {
  const response = await worker.fetch(
    new Request("https://example.test/health"),
    {},
  );
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    ok: true,
    service: "streamora-watch",
    version: 2,
  });
});

test("room fan-out excludes sender and rejects oversized frames", async () => {
  globalThis.WebSocketRequestResponsePair = class {
    constructor(request, response) {
      this.request = request;
      this.response = response;
    }
  };
  const sent = [];
  const peer = { readyState: 1, send: (message) => sent.push(message) };
  const roomObject = new WatchRoom({
    setWebSocketAutoResponse() {},
    getWebSockets: () => [sender, peer],
  });
  let attachment = {
    tokens: RATE_BURST,
    updatedAtMs: Date.now(),
    violations: 0,
  };
  let closeCode = null;
  const sender = {
    deserializeAttachment: () => attachment,
    serializeAttachment: (value) => { attachment = value; },
    close: (code) => { closeCode = code; },
  };

  await roomObject.webSocketMessage(sender, "ciphertext");
  assert.deepEqual(sent, ["ciphertext"]);

  await roomObject.webSocketMessage(
    sender,
    "x".repeat(MAX_FRAME_CHARS + 1),
  );
  assert.equal(closeCode, 1009);
  assert.deepEqual(sent, ["ciphertext"]);
});

test("close codes echoed to peers are always legal", () => {
  assert.equal(echoableCloseCode(1000), 1000);
  assert.equal(echoableCloseCode(1001), 1000);
  assert.equal(echoableCloseCode(1005), 1000);
  assert.equal(echoableCloseCode(1006), 1000);
  assert.equal(echoableCloseCode(4000), 4000);
  assert.equal(echoableCloseCode(4999), 4999);
  assert.equal(echoableCloseCode(5000), 1000);
});

test("durable object failure is a retryable 503, not a 500", async () => {
  const env = {
    WATCH_ROOMS: {
      idFromName: () => "id",
      get: () => ({
        fetch: async () => { throw new Error("boom"); },
      }),
    },
  };
  const response = await worker.fetch(
    new Request(`https://example.test/v1/room/${room}`, {
      headers: { Upgrade: "websocket" },
    }),
    env,
  );
  assert.equal(response.status, 503);
  assert.equal(response.headers.get("retry-after"), "2");
});

test("health rejects writes", async () => {
  const response = await worker.fetch(
    new Request("https://example.test/health", { method: "POST" }),
    {},
  );
  assert.equal(response.status, 405);
});
