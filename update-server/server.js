import http from "node:http";
import { Readable } from "node:stream";
const PORT = Number(process.env.PORT || 10000);
const OWNER = process.env.GITHUB_OWNER || "tomasramsis43-afk";
const REPO = process.env.GITHUB_REPO || "NabdTV";
const TOKEN = process.env.GITHUB_TOKEN;
const API = "https://api.github.com";
function send(res, status, body, headers = {}) {
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff", "referrer-policy": "no-referrer", ...headers });
  res.end(JSON.stringify(body));
}
function githubHeaders(accept = "application/vnd.github+json") {
  return { accept, "x-github-api-version": "2022-11-28", "user-agent": "NabdTV-Update-Service", authorization: "Bearer " + TOKEN };
}
async function githubJson(url) {
  const response = await fetch(url, { headers: githubHeaders(), signal: AbortSignal.timeout(15000) });
  if (!response.ok) throw new Error("GitHub API returned " + response.status);
  const text = await response.text();
  if (Buffer.byteLength(text, "utf8") > 2 * 1024 * 1024) throw new Error("GitHub response too large");
  return JSON.parse(text);
}
async function latestRelease() {
  if (!TOKEN) throw new Error("Update service is not configured");
  return githubJson(API + "/repos/" + OWNER + "/" + REPO + "/releases/latest");
}
const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || "/", "http://" + (req.headers.host || "localhost"));
  if (req.method === "GET" && url.pathname === "/healthz") return send(res, 200, { ok: true, service: "nabdtv-update-server" });
  if (req.method !== "GET") { res.setHeader("allow", "GET"); return send(res, 405, { error: "method_not_allowed" }); }
  try {
    const release = await latestRelease();
    const apkAssets = (release.assets || []).filter(a => typeof a.name === "string" && a.name.toLowerCase().endsWith(".apk"));
    if (url.pathname === "/v1/update") {
      if (!apkAssets.length) return send(res, 404, { error: "no_apk_asset" });
      const currentVersion = (url.searchParams.get("versionName") || "").slice(0, 80);
      return send(res, 200, { updateAvailable: currentVersion !== release.tag_name, latestVersion: release.tag_name, releaseName: release.name || release.tag_name, releaseNotes: (release.body || "").slice(0, 12000), publishedAt: release.published_at, htmlUrl: release.html_url, assets: apkAssets.map(a => ({ id: a.id, name: a.name, size: a.size, digest: a.digest || null, downloadPath: "/v1/download/" + a.id })) });
    }
    const match = url.pathname.match(/^\/v1\/download\/(\d+)$/);
    if (match) {
      const asset = apkAssets.find(a => String(a.id) === match[1]);
      if (!asset) return send(res, 404, { error: "asset_not_found" });
      const upstream = await fetch(API + "/repos/" + OWNER + "/" + REPO + "/releases/assets/" + asset.id, { headers: githubHeaders("application/octet-stream"), redirect: "follow", signal: AbortSignal.timeout(60000) });
      if (!upstream.ok || !upstream.body) return send(res, 502, { error: "asset_download_failed", upstreamStatus: upstream.status });
      res.writeHead(200, { "content-type": "application/vnd.android.package-archive", "content-length": String(asset.size), "content-disposition": "attachment; filename=\"" + asset.name.replace(/["\\r\\n]/g, "_") + "\"", "cache-control": "private, no-store", "x-content-type-options": "nosniff", ...(asset.digest ? { "x-asset-digest": asset.digest } : {}) });
      Readable.fromWeb(upstream.body).pipe(res);
      return;
    }
    return send(res, 404, { error: "not_found" });
  } catch (error) {
    const message = error instanceof Error ? error.message : "internal_error";
    const status = message.includes("not configured") ? 503 : 502;
    return send(res, status, { error: status === 503 ? "not_configured" : "upstream_unavailable" });
  }
});
server.listen(PORT, "0.0.0.0", () => console.log("NabdTV update service listening on " + PORT));
