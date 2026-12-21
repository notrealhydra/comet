/**
 * Pure server-side song recognition proxy logic.
 * - Verifies Firebase ID token (caller supplies verifyIdToken).
 * - Checks active app access in /user_access/{uid} (or admin role in /admins/{uid}).
 * - Enforces per-user sliding-window rate limiting.
 * - Forwards short clip bytes to AudD using the server-side AUDD_API_TOKEN secret only.
 * - Never persists raw audio clips on disk or in Firestore.
 */

export const MAX_AUDIO_BYTES = 2 * 1024 * 1024; // 2 MB cap for short 10s clips
export const DEFAULT_RATE_LIMIT_MAX = 6;
export const DEFAULT_RATE_LIMIT_WINDOW_MS = 60_000;

export function isUserAccessActive(accessDoc, isAdmin, nowMs = Date.now()) {
  if (isAdmin) return true;
  if (!accessDoc || accessDoc.accessStatus !== "approved") return false;
  const expires = accessDoc.accessExpiresAt;
  if (expires == null) return true; // Lifetime pass
  const expMs =
    typeof expires === "number"
      ? expires
      : typeof expires.toMillis === "function"
        ? expires.toMillis()
        : expires instanceof Date
          ? expires.getTime()
          : NaN;
  if (Number.isNaN(expMs)) return false;
  return expMs > nowMs;
}

export function extractBearerToken(authHeader) {
  if (typeof authHeader !== "string") return null;
  const trimmed = authHeader.trim();
  if (!trimmed.toLowerCase().startsWith("bearer ")) return null;
  const token = trimmed.slice(7).trim();
  return token.length > 0 ? token : null;
}

export function normalizeAudDResponse(payload) {
  if (!payload || payload.status !== "success" || !payload.result) {
    return { match: null };
  }
  const r = payload.result;
  const title = typeof r.title === "string" ? r.title.trim() : "";
  const artist = typeof r.artist === "string" ? r.artist.trim() : "";
  if (!title || !artist) return { match: null };

  const appleArtwork = r.apple_music?.artwork?.url
    ? String(r.apple_music.artwork.url)
        .replace("{w}", "600")
        .replace("{h}", "600")
    : null;
  const spotifyArtwork = r.spotify?.album?.images?.[0]?.url ?? null;

  return {
    match: {
      id: r.song_link || `${title.toLowerCase()}|${artist.toLowerCase()}`,
      title,
      artist,
      album: typeof r.album === "string" && r.album.trim() ? r.album.trim() : null,
      artworkUrl: spotifyArtwork || appleArtwork || null,
      releaseDate:
        typeof r.release_date === "string" && r.release_date.trim()
          ? r.release_date.trim()
          : null,
      isrc:
        typeof r.spotify?.external_ids?.isrc === "string"
          ? r.spotify.external_ids.isrc
          : typeof r.apple_music?.isrc === "string"
            ? r.apple_music.isrc
            : null,
      provider: "AudD",
    },
  };
}

export async function callAudDApi({
  audioBuffer,
  mimeType = "audio/mp4",
  apiToken,
  fetchImpl = globalThis.fetch,
}) {
  if (!apiToken || !String(apiToken).trim()) {
    throw new Error("AUDD_API_TOKEN secret is not configured");
  }
  const form = new FormData();
  form.append("api_token", String(apiToken).trim());
  form.append("return", "apple_music,spotify");
  form.append(
    "file",
    new Blob([audioBuffer], { type: mimeType || "audio/mp4" }),
    "clip.m4a",
  );

  const response = await fetchImpl("https://api.audd.io/", {
    method: "POST",
    body: form,
  });
  if (!response.ok) {
    throw new Error(`AudD upstream HTTP ${response.status}`);
  }
  const json = await response.json();
  if (json.status === "error") {
    const message = json.error?.error_message || "AudD recognition error";
    throw new Error(message);
  }
  return normalizeAudDResponse(json);
}

/**
 * Orchestrates request validation, Auth, access check, rate limit, and provider call.
 * Returns `{ status, headers?, body }` so it can run inside Cloud Functions or unit tests.
 */
export async function handleRecogniseRequest({
  method,
  authHeader,
  audioBuffer,
  mimeType = "audio/mp4",
  auddApiToken,
  verifyIdToken,
  getUserAccess,
  checkIsAdmin,
  consumeRateLimit,
  recognizeFn = callAudDApi,
  nowMs = Date.now(),
  maxBytes = MAX_AUDIO_BYTES,
}) {
  if (method !== "POST") {
    return { status: 405, body: { error: "Method not allowed" } };
  }

  const token = extractBearerToken(authHeader);
  if (!token) {
    return { status: 401, body: { error: "Missing Bearer token" } };
  }

  let decoded;
  try {
    decoded = await verifyIdToken(token);
  } catch {
    return { status: 401, body: { error: "Invalid auth token" } };
  }
  const uid = decoded?.uid;
  if (!uid) {
    return { status: 401, body: { error: "Invalid auth identity" } };
  }

  const [accessDoc, isAdmin] = await Promise.all([
    getUserAccess(uid),
    checkIsAdmin(uid, decoded),
  ]);
  if (!isUserAccessActive(accessDoc, isAdmin, nowMs)) {
    return { status: 403, body: { error: "Active Comet access required" } };
  }

  if (!audioBuffer || audioBuffer.length === 0) {
    return { status: 400, body: { error: "Audio clip is required" } };
  }
  if (audioBuffer.length > maxBytes) {
    return { status: 413, body: { error: "Audio clip exceeds maximum size" } };
  }

  const rate = await consumeRateLimit(uid, nowMs);
  if (!rate.allowed) {
    return {
      status: 429,
      headers: { "Retry-After": String(rate.retryAfterSeconds ?? 60) },
      body: { error: "Rate limit exceeded" },
    };
  }

  if (!auddApiToken || !String(auddApiToken).trim()) {
    return { status: 503, body: { error: "Recognition provider is not configured" } };
  }

  try {
    const result = await recognizeFn({
      audioBuffer,
      mimeType,
      apiToken: auddApiToken,
    });
    return { status: 200, body: result };
  } catch (err) {
    return {
      status: 502,
      body: { error: err?.message || "Upstream recognition failed" },
    };
  }
}

/** Pure in-memory rate limiter for tests. */
export function createInMemoryRateLimiter(
  maxRequests = DEFAULT_RATE_LIMIT_MAX,
  windowMs = DEFAULT_RATE_LIMIT_WINDOW_MS,
) {
  const buckets = new Map();
  return async function consume(uid, nowMs = Date.now()) {
    const existing = buckets.get(uid) || [];
    const active = existing.filter((ts) => nowMs - ts < windowMs);
    if (active.length >= maxRequests) {
      const oldest = active[0];
      const retryAfterSeconds = Math.max(1, Math.ceil((windowMs - (nowMs - oldest)) / 1000));
      buckets.set(uid, active);
      return { allowed: false, retryAfterSeconds };
    }
    active.push(nowMs);
    buckets.set(uid, active);
    return { allowed: true, remaining: maxRequests - active.length };
  };
}
