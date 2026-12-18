export const MAX_MEMBERS = 32;
export const MAX_FRAME_CHARS = 12_288;
export const RATE_BURST = 30;
export const RATE_REFILL_PER_SECOND = 10;

const ROOM_PATH = /^\/v1\/room\/([0-9a-f]{64})$/;

export function roomIdFromPath(pathname) {
  const match = ROOM_PATH.exec(pathname);
  return match ? match[1] : null;
}

export function takeToken(state, nowMs) {
  const elapsedSeconds = Math.max(0, nowMs - state.updatedAtMs) / 1000;
  const tokens = Math.min(
    RATE_BURST,
    state.tokens + elapsedSeconds * RATE_REFILL_PER_SECOND,
  );
  if (tokens < 1) {
    return { allowed: false, state: { tokens, updatedAtMs: nowMs } };
  }
  return {
    allowed: true,
    state: { tokens: tokens - 1, updatedAtMs: nowMs },
  };
}


/**
 * Close codes that may legally be echoed back to a peer. Reserved
 * codes (1005/1006/1015) and anything outside 1000 / 3000-4999
 * must never be sent on the wire; echoing them can make the
 * runtime throw and turn a clean close into an abnormal one.
 */
export function echoableCloseCode(code) {
  return code === 1000 || (code >= 3000 && code <= 4999) ? code : 1000;
}
