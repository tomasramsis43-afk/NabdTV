"use strict";

const http = require("node:http");
const { Readable } = require("node:stream");
const { pipeline } = require("node:stream/promises");
const { createRateLimiter } = require("./rate-limiter");
const { createPairStore, mintCustomToken } = require("./pair-service");

const PORT = Number(process.env.PORT || 10000);
const HOST = "0.0.0.0";
const REPOSITORY = process.env.GITHUB_REPOSITORY || "tomasramsis43-afk/NabdTV";
const GITHUB_API = "https://api.github.com";
const MAX_APK_BYTES = 150 * 1024 * 1024;
const RELEASE_CACHE_MS = 60_000;
let releaseCache = null;

function securityHeaders(res) {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Referrer-Policy", "no-referrer");
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("X-Frame-Options", "DENY");
}

function sendJson(res, status, data) {
  securityHeaders(res);
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8" });
  res.end(JSON.stringify(data));
}

const rateAllowed = createRateLimiter();
const pairStore = createPairStore();

function readJson(req, maxBytes = 4096) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > maxBytes) { req.destroy(); reject(Object.assign(new Error("Body too large"), { status: 413 })); return; }
      chunks.push(chunk);
    });
    req.on("end", () => {
      try { resolve(JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}")); }
      catch { reject(Object.assign(new Error("Invalid JSON"), { status: 400 })); }
    });
    req.on("error", reject);
  });
}

// TV sign-in with a code (device-code flow): the TV shows a code, the signed-in phone approves it.
async function handlePair(req, res, action) {
  try {
    if (action === "start") {
      if (!rateAllowed(req, 20)) return sendJson(res, 429, { error: "Too many requests" });
      return sendJson(res, 200, pairStore.start());
    }
    if (action === "poll") {
      if (!rateAllowed(req, 120)) return sendJson(res, 429, { error: "Too many requests" });
      const body = await readJson(req);
      return sendJson(res, 200, pairStore.poll(body.code, body.pollToken));
    }
    if (action === "confirm") {
      if (!rateAllowed(req, 10)) return sendJson(res, 429, { error: "Too many requests" });
      const auth = String(req.headers.authorization || "");
      const idToken = auth.startsWith("Bearer ") ? auth.slice(7) : "";
      const body = await readJson(req);
      if (!idToken || !pairStore.isOpen(body.code)) return sendJson(res, 400, { error: "Invalid or expired code" });
      let minted;
      try { minted = await mintCustomToken(idToken); }
      catch (error) {
        if (error.status === 503) throw error;
        return sendJson(res, 401, { error: "Sign-in could not be verified" });
      }
      return pairStore.confirm(body.code, minted.customToken, minted.email)
        ? sendJson(res, 200, { ok: true })
        : sendJson(res, 400, { error: "Invalid or expired code" });
    }
    return sendJson(res, 404, { error: "Not found" });
  } catch (error) {
    const status = Number.isInteger(error.status) ? error.status : 500;
    return sendJson(res, status, { error: status === 503 ? "Pairing is not configured yet" : "Request failed" });
  }
}

function githubHeaders(accept = "application/vnd.github+json") {
  const token = process.env.GITHUB_TOKEN;
  if (!token) throw new Error("GITHUB_TOKEN is not configured");
  return {
    Accept: accept,
    Authorization: `Bearer ${token}`,
    "X-GitHub-Api-Version": "2022-11-28",
    "User-Agent": "NabdTV-Update-Service"
  };
}

async function githubJson(path) {
  const response = await fetch(`${GITHUB_API}${path}`, {
    headers: githubHeaders(),
    signal: AbortSignal.timeout(12_000)
  });
  if (!response.ok) {
    const error = new Error(`GitHub API returned ${response.status}`);
    error.status = response.status;
    throw error;
  }
  return response.json();
}

async function getLatestRelease() {
  if (releaseCache && Date.now() - releaseCache.cachedAt < RELEASE_CACHE_MS) {
    return releaseCache.value;
  }

  const release = await githubJson(`/repos/${REPOSITORY}/releases/latest`);
  const assets = Array.isArray(release.assets) ? release.assets : [];
  const apk = assets
    .filter((asset) => typeof asset.name === "string" && asset.name.toLowerCase().endsWith(".apk"))
    .sort((a, b) => {
      const aRelease = a.name.toLowerCase().includes("release");
      const bRelease = b.name.toLowerCase().includes("release");
      return Number(bRelease) - Number(aRelease);
    })[0];

  if (!apk || !Number.isSafeInteger(apk.size) || apk.size <= 0 || apk.size > MAX_APK_BYTES) {
    const error = new Error("Latest GitHub release does not contain a valid APK asset");
    error.status = 502;
    throw error;
  }

  const digest = typeof apk.digest === "string" && /^sha256:[a-f0-9]{64}$/i.test(apk.digest)
    ? apk.digest.slice(7).toLowerCase()
    : null;

  const value = {
    version: String(release.tag_name || "").replace(/^v/i, ""),
    tag: release.tag_name,
    name: release.name || release.tag_name,
    notes: release.body || "",
    publishedAt: release.published_at || null,
    fileName: apk.name,
    sizeBytes: apk.size,
    sha256: digest,
    downloadUrl: "/api/v1/releases/download",
    releaseUrl: release.html_url
  };

  releaseCache = { cachedAt: Date.now(), value, assetId: apk.id, assetName: apk.name, assetSize: apk.size };
  return value;
}

function handleError(res, error) {
  if (res.headersSent) {
    res.destroy(error);
    return;
  }
  const status = error.message === "GITHUB_TOKEN is not configured"
    ? 503
    : (Number.isInteger(error.status) ? error.status : 502);
  sendJson(res, status, {
    error: status === 503 ? "Update service is not configured yet" : "Unable to retrieve update information"
  });
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || "/", "http://localhost");

  if (req.method === "GET" && url.pathname === "/health") {
    return sendJson(res, 200, { ok: true, service: "nabdtv-update-server" });
  }

  if (req.method === "POST" && url.pathname.startsWith("/api/v1/pair/")) {
    return handlePair(req, res, url.pathname.slice("/api/v1/pair/".length));
  }

  if (req.method !== "GET") {
    return sendJson(res, 405, { error: "Method not allowed" });
  }

  if (url.pathname === "/api/v1/releases/latest") {
    if (!rateAllowed(req, 60)) return sendJson(res, 429, { error: "Too many requests" });
    try {
      return sendJson(res, 200, await getLatestRelease());
    } catch (error) {
      return handleError(res, error);
    }
  }

  if (url.pathname === "/api/v1/releases/download") {
    if (!rateAllowed(req, 10)) return sendJson(res, 429, { error: "Too many download requests" });
    try {
      const release = await getLatestRelease();
      if (!release.sha256) {
        return sendJson(res, 502, { error: "Release asset is missing a SHA-256 digest" });
      }
      const assetId = releaseCache.assetId;
      const response = await fetch(
        `${GITHUB_API}/repos/${REPOSITORY}/releases/assets/${assetId}`,
        { headers: githubHeaders("application/octet-stream"), signal: AbortSignal.timeout(30_000) }
      );
      if (!response.ok || !response.body) {
        const error = new Error(`GitHub asset download returned ${response.status}`);
        error.status = 502;
        throw error;
      }

      securityHeaders(res);
      res.writeHead(200, {
        "Content-Type": "application/vnd.android.package-archive",
        "Content-Length": String(release.sizeBytes),
        "Content-Disposition": `attachment; filename="${release.fileName.replace(/[^a-zA-Z0-9._-]/g, "_")}"`,
        "X-Checksum-Sha256": release.sha256
      });
      await pipeline(Readable.fromWeb(response.body), res);
      return;
    } catch (error) {
      return handleError(res, error);
    }
  }

  return sendJson(res, 404, { error: "Not found" });
});

server.requestTimeout = 15_000;
server.headersTimeout = 10_000;
server.keepAliveTimeout = 5_000;
server.listen(PORT, HOST, () => {
  console.log(`NabdTV update service listening on ${HOST}:${PORT}`);
});

process.on("SIGTERM", () => server.close(() => process.exit(0)));
process.on("SIGINT", () => server.close(() => process.exit(0)));
