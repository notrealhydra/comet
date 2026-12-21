import test from "node:test";
import assert from "node:assert/strict";
import {
  MAX_AUDIO_BYTES,
  createInMemoryRateLimiter,
  handleRecogniseRequest,
  normalizeAudDResponse,
} from "../src/recogniseCore.mjs";

const NOW = 1_700_000_000_000;

function baseDeps(overrides = {}) {
  return {
    method: "POST",
    authHeader: "Bearer valid-token",
    audioBuffer: Buffer.from("fake-m4a-bytes"),
    mimeType: "audio/mp4",
    auddApiToken: "secret-test-only",
    verifyIdToken: async (tok) => {
      if (tok === "valid-token") return { uid: "user1", email: "user1@example.com", email_verified: true };
      throw new Error("bad token");
    },
    getUserAccess: async () => ({ accessStatus: "approved", accessExpiresAt: NOW + 86_400_000 }),
    checkIsAdmin: async () => false,
    consumeRateLimit: createInMemoryRateLimiter(2, 60_000),
    recognizeFn: async () => ({
      match: {
        id: "audd-1",
        title: "Starlight",
        artist: "Muse",
        album: "Black Holes and Revelations",
        provider: "AudD",
      },
    }),
    nowMs: NOW,
    ...overrides,
  };
}

test("rejects non-POST methods", async () => {
  const res = await handleRecogniseRequest(baseDeps({ method: "GET" }));
  assert.equal(res.status, 405);
});

test("rejects missing or invalid bearer tokens", async () => {
  const missing = await handleRecogniseRequest(baseDeps({ authHeader: "" }));
  assert.equal(missing.status, 401);

  const invalid = await handleRecogniseRequest(baseDeps({ authHeader: "Bearer wrong" }));
  assert.equal(invalid.status, 401);
});

test("rejects pending, revoked, and expired users", async () => {
  const pending = await handleRecogniseRequest(
    baseDeps({ getUserAccess: async () => ({ accessStatus: "pending" }) }),
  );
  assert.equal(pending.status, 403);

  const revoked = await handleRecogniseRequest(
    baseDeps({ getUserAccess: async () => ({ accessStatus: "revoked" }) }),
  );
  assert.equal(revoked.status, 403);

  const expired = await handleRecogniseRequest(
    baseDeps({
      getUserAccess: async () => ({ accessStatus: "approved", accessExpiresAt: NOW - 1 }),
    }),
  );
  assert.equal(expired.status, 403);
});

test("allows lifetime approved users and admins", async () => {
  const lifetime = await handleRecogniseRequest(
    baseDeps({ getUserAccess: async () => ({ accessStatus: "approved", accessExpiresAt: null }) }),
  );
  assert.equal(lifetime.status, 200);
  assert.equal(lifetime.body.match.title, "Starlight");

  const admin = await handleRecogniseRequest(
    baseDeps({
      getUserAccess: async () => null,
      checkIsAdmin: async () => true,
    }),
  );
  assert.equal(admin.status, 200);
});

test("validates clip presence and max size", async () => {
  const empty = await handleRecogniseRequest(baseDeps({ audioBuffer: Buffer.alloc(0) }));
  assert.equal(empty.status, 400);

  const big = await handleRecogniseRequest(
    baseDeps({ audioBuffer: Buffer.alloc(MAX_AUDIO_BYTES + 1) }),
  );
  assert.equal(big.status, 413);
});

test("enforces per-user rate limit with Retry-After", async () => {
  const limiter = createInMemoryRateLimiter(2, 60_000);
  const first = await handleRecogniseRequest(baseDeps({ consumeRateLimit: limiter }));
  const second = await handleRecogniseRequest(baseDeps({ consumeRateLimit: limiter }));
  const third = await handleRecogniseRequest(baseDeps({ consumeRateLimit: limiter }));
  assert.equal(first.status, 200);
  assert.equal(second.status, 200);
  assert.equal(third.status, 429);
  assert.ok(Number(third.headers["Retry-After"]) >= 1);

  // After window elapses, user is allowed again.
  const later = await handleRecogniseRequest(
    baseDeps({ consumeRateLimit: limiter, nowMs: NOW + 61_000 }),
  );
  assert.equal(later.status, 200);
});

test("handles missing server secret and upstream errors safely", async () => {
  const missingSecret = await handleRecogniseRequest(baseDeps({ auddApiToken: "" }));
  assert.equal(missingSecret.status, 503);

  const upstream = await handleRecogniseRequest(
    baseDeps({
      recognizeFn: async () => {
        throw new Error("AudD down");
      },
    }),
  );
  assert.equal(upstream.status, 502);
  assert.equal(upstream.body.error, "AudD down");
});

test("normalizes AudD payload with artwork and no-match fallback", () => {
  assert.deepEqual(normalizeAudDResponse({ status: "success", result: null }), { match: null });
  const normalized = normalizeAudDResponse({
    status: "success",
    result: {
      title: "Midnight City",
      artist: "M83",
      album: "Hurry Up, We're Dreaming",
      release_date: "2011-10-18",
      song_link: "https://lis.tn/example",
      spotify: {
        album: { images: [{ url: "https://img.example/cover.jpg" }] },
        external_ids: { isrc: "US2S71122301" },
      },
    },
  });
  assert.equal(normalized.match.title, "Midnight City");
  assert.equal(normalized.match.artworkUrl, "https://img.example/cover.jpg");
  assert.equal(normalized.match.isrc, "US2S71122301");
  assert.equal(normalized.match.provider, "AudD");
});
