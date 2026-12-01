"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const { createRateLimiter } = require("../rate-limiter");

function request(forwarded, remoteAddress = "127.0.0.1") {
  return {
    headers: forwarded === undefined ? {} : { "x-forwarded-for": forwarded },
    socket: { remoteAddress }
  };
}

test("rate limits by Render's first forwarded client address", () => {
  const rateAllowed = createRateLimiter();
  const req = request("203.0.113.10, 10.0.0.2");
  assert.equal(rateAllowed(req, 1), true);
  assert.equal(rateAllowed(req, 1), false);
});

test("falls back to the socket address when forwarded header is empty", () => {
  const rateAllowed = createRateLimiter();
  assert.equal(rateAllowed(request(" , ", "192.0.2.5"), 1), true);
  assert.equal(rateAllowed(request(undefined, "192.0.2.5"), 1), false);
});

test("resets a client's counter after the fixed window", () => {
  let clock = 1_000;
  const rateAllowed = createRateLimiter({ now: () => clock });
  const req = request("198.51.100.7");
  assert.equal(rateAllowed(req, 1, 500), true);
  assert.equal(rateAllowed(req, 1, 500), false);
  clock += 500;
  assert.equal(rateAllowed(req, 1, 500), true);
});

test("keeps the bucket map bounded when many addresses arrive", () => {
  const rateAllowed = createRateLimiter({ maxBuckets: 2 });
  assert.equal(rateAllowed(request("192.0.2.1"), 1), true);
  assert.equal(rateAllowed(request("192.0.2.2"), 1), true);
  assert.equal(rateAllowed(request("192.0.2.3"), 1), true);
  // The oldest entry was evicted to make room; a fresh request is allowed.
  assert.equal(rateAllowed(request("192.0.2.1"), 1), true);
});

test("rejects an invalid bucket limit", () => {
  assert.throws(() => createRateLimiter({ maxBuckets: 0 }), TypeError);
});
