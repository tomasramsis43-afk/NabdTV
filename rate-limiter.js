"use strict";

const DEFAULT_MAX_BUCKETS = 10_000;

/**
 * Creates a bounded, in-memory fixed-window rate limiter.
 * Render documents the original client address as the first X-Forwarded-For value.
 */
function createRateLimiter({ maxBuckets = DEFAULT_MAX_BUCKETS, now = Date.now } = {}) {
  if (!Number.isInteger(maxBuckets) || maxBuckets < 1) {
    throw new TypeError("maxBuckets must be a positive integer");
  }

  const buckets = new Map();

  return function rateAllowed(req, limit, windowMs = 60_000) {
    const forwarded = req.headers?.["x-forwarded-for"];
    const first = typeof forwarded === "string"
      ? forwarded.split(",").map((part) => part.trim()).find(Boolean)
      : null;
    const ip = first || req.socket?.remoteAddress || "unknown";
    const currentTime = now();

    let entry = buckets.get(ip);
    if (!entry || currentTime - entry.startedAt >= windowMs) {
      if (!entry && buckets.size >= maxBuckets) {
        for (const [key, value] of buckets) {
          if (currentTime - value.startedAt >= windowMs) buckets.delete(key);
        }
        if (buckets.size >= maxBuckets) {
          buckets.delete(buckets.keys().next().value);
        }
      }
      entry = { startedAt: currentTime, count: 0 };
      buckets.set(ip, entry);
    }

    entry.count += 1;
    return entry.count <= limit;
  };
}

module.exports = { createRateLimiter };
