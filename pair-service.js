"use strict";

const crypto = require("node:crypto");

const PAIR_TTL_MS = 5 * 60 * 1000;
const MAX_PENDING = 2000;
const CODE_LENGTH = 6;
// No 0/O/1/I/L: the code is read from a TV screen and typed on a phone.
const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

const sha256 = (value) => crypto.createHash("sha256").update(String(value)).digest();

/**
 * In-memory store for TV pairing codes (device-code flow). Nothing sensitive lives here for long:
 * a code lives five minutes and a Firebase custom token is handed out exactly once, then deleted.
 */
function createPairStore({ now = Date.now, randomInt = crypto.randomInt } = {}) {
  const pending = new Map(); // code -> { pollHash, customToken, expiresAt }

  function sweep() {
    const t = now();
    for (const [code, entry] of pending) if (entry.expiresAt <= t) pending.delete(code);
  }

  function newCode() {
    let code = "";
    for (let i = 0; i < CODE_LENGTH; i += 1) code += ALPHABET[randomInt(ALPHABET.length)];
    return code;
  }

  return {
    /** TV: creates a code to show on screen and a secret only this TV knows (used to collect the result). */
    start() {
      sweep();
      if (pending.size >= MAX_PENDING) {
        const error = new Error("Too many pending pairings");
        error.status = 429;
        throw error;
      }
      let code = newCode();
      while (pending.has(code)) code = newCode();
      const pollToken = crypto.randomBytes(24).toString("hex");
      pending.set(code, { pollHash: sha256(pollToken), customToken: null, email: "", expiresAt: now() + PAIR_TTL_MS });
      return { code, pollToken, expiresInSec: PAIR_TTL_MS / 1000 };
    },

    /** True when [code] is waiting for a phone to approve it. */
    isOpen(code) {
      sweep();
      const entry = pending.get(String(code || "").toUpperCase());
      return Boolean(entry && !entry.customToken);
    },

    /** Phone: attaches the sign-in token for the TV. False when the code is unknown, expired or already used. */
    confirm(code, customToken, email = "") {
      sweep();
      const entry = pending.get(String(code || "").toUpperCase());
      if (!entry || entry.customToken) return false;
      entry.customToken = customToken;
      entry.email = String(email || "");
      return true;
    },

    /** TV: pending / expired / ok. The token is returned once and the entry is removed. */
    poll(code, pollToken) {
      sweep();
      const key = String(code || "").toUpperCase();
      const entry = pending.get(key);
      if (!entry) return { status: "expired" };
      if (!crypto.timingSafeEqual(entry.pollHash, sha256(pollToken))) return { status: "expired" };
      if (!entry.customToken) return { status: "pending" };
      pending.delete(key);
      return { status: "ok", customToken: entry.customToken, email: entry.email };
    },

    size: () => pending.size
  };
}

let adminSdk = null;
/** Firebase Admin is loaded lazily, so the update service keeps working when pairing is not configured. */
function getAdmin() {
  if (adminSdk) return adminSdk;
  const raw = process.env.FIREBASE_SERVICE_ACCOUNT;
  if (!raw) {
    const error = new Error("FIREBASE_SERVICE_ACCOUNT is not configured");
    error.status = 503;
    throw error;
  }
  const admin = require("firebase-admin");
  admin.initializeApp({ credential: admin.credential.cert(JSON.parse(raw)) });
  adminSdk = admin;
  return admin;
}

/** Verifies the phone's Firebase ID token and mints a custom token for the same account (the email is only shown on the TV). */
async function mintCustomToken(idToken) {
  const admin = getAdmin();
  const decoded = await admin.auth().verifyIdToken(idToken, true);
  return { customToken: await admin.auth().createCustomToken(decoded.uid), email: decoded.email || "" };
}

module.exports = { createPairStore, mintCustomToken, PAIR_TTL_MS };
