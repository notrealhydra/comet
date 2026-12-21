import { initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";
import { defineSecret } from "firebase-functions/params";
import { onRequest } from "firebase-functions/v2/https";
import {
  DEFAULT_RATE_LIMIT_MAX,
  DEFAULT_RATE_LIMIT_WINDOW_MS,
  handleRecogniseRequest,
} from "./src/recogniseCore.mjs";

initializeApp();

const AUDD_API_TOKEN = defineSecret("AUDD_API_TOKEN");
const PRIMARY_DEVELOPER_EMAIL = "teamkelp@proton.me";

async function consumeFirestoreRateLimit(uid, nowMs) {
  const db = getFirestore();
  const ref = db.collection("rate_limits").doc(`${uid}_recognise`);
  return db.runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    const data = snap.exists ? snap.data() : {};
    const prev = Array.isArray(data?.timestampsMs) ? data.timestampsMs : [];
    const active = prev.filter((ts) => typeof ts === "number" && nowMs - ts < DEFAULT_RATE_LIMIT_WINDOW_MS);
    if (active.length >= DEFAULT_RATE_LIMIT_MAX) {
      const oldest = active[0];
      const retryAfterSeconds = Math.max(
        1,
        Math.ceil((DEFAULT_RATE_LIMIT_WINDOW_MS - (nowMs - oldest)) / 1000),
      );
      return { allowed: false, retryAfterSeconds };
    }
    active.push(nowMs);
    tx.set(ref, { timestampsMs: active, updatedAtMs: nowMs });
    return { allowed: true, remaining: DEFAULT_RATE_LIMIT_MAX - active.length };
  });
}

function extractMultipartAudio(rawBody, contentType) {
  if (!rawBody || !contentType) return { buffer: null, mimeType: "audio/mp4" };
  if (!contentType.toLowerCase().includes("multipart/form-data")) {
    return { buffer: rawBody, mimeType: contentType.split(";")[0].trim() || "audio/mp4" };
  }
  const match = /boundary=(?:"([^"]+)"|([^;\s]+))/i.exec(contentType);
  if (!match) return { buffer: null, mimeType: "audio/mp4" };
  const boundary = Buffer.from(`--${match[1] || match[2]}`);
  const headerSep = Buffer.from("\r\n\r\n");

  let cursor = rawBody.indexOf(boundary);
  while (cursor !== -1) {
    const partStart = cursor + boundary.length;
    if (rawBody.slice(partStart, partStart + 2).toString() === "--") break;
    const nextBoundary = rawBody.indexOf(boundary, partStart);
    if (nextBoundary === -1) break;
    const part = rawBody.slice(partStart, nextBoundary);
    const sepIdx = part.indexOf(headerSep);
    if (sepIdx !== -1) {
      const headers = part.slice(0, sepIdx).toString("utf8");
      if (/name="audio"/i.test(headers)) {
        const mimeMatch = /Content-Type:\s*([^\r\n;]+)/i.exec(headers);
        const body = part.slice(sepIdx + headerSep.length);
        const trimmed =
          body.length >= 2 && body[body.length - 2] === 13 && body[body.length - 1] === 10
            ? body.slice(0, body.length - 2)
            : body;
        return {
          buffer: trimmed,
          mimeType: mimeMatch ? mimeMatch[1].trim() : "audio/mp4",
        };
      }
    }
    cursor = nextBoundary;
  }
  return { buffer: null, mimeType: "audio/mp4" };
}

/**
 * HTTPS Cloud Function proxy for song recognition via AudD.
 * Deploy manually only after setting secret:
 *   firebase functions:secrets:set AUDD_API_TOKEN
 */
export const recogniseSong = onRequest(
  { secrets: [AUDD_API_TOKEN], maxInstances: 5, timeoutSeconds: 30, memory: "256MiB" },
  async (req, res) => {
    const db = getFirestore();
    const { buffer, mimeType } = extractMultipartAudio(
      req.rawBody,
      req.headers["content-type"] || "",
    );

    const outcome = await handleRecogniseRequest({
      method: req.method,
      authHeader: req.headers.authorization || "",
      audioBuffer: buffer,
      mimeType,
      auddApiToken: AUDD_API_TOKEN.value(),
      verifyIdToken: (token) => getAuth().verifyIdToken(token),
      getUserAccess: async (uid) => {
        const snap = await db.collection("user_access").doc(uid).get();
        return snap.exists ? snap.data() : null;
      },
      checkIsAdmin: async (uid, decoded) => {
        if (
          decoded?.email?.toLowerCase() === PRIMARY_DEVELOPER_EMAIL &&
          decoded?.email_verified === true
        ) {
          return true;
        }
        const snap = await db.collection("admins").doc(uid).get();
        return snap.exists;
      },
      consumeRateLimit: consumeFirestoreRateLimit,
    });

    if (outcome.headers) {
      for (const [k, v] of Object.entries(outcome.headers)) {
        res.set(k, v);
      }
    }
    res.status(outcome.status).json(outcome.body);
  },
);
