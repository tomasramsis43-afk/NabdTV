"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { createPairStore, PAIR_TTL_MS } = require("../pair-service");

test("pairing hands the token out once", () => {
  const s = createPairStore();
  const { code, pollToken } = s.start();
  assert.equal(code.length, 6);
  assert.deepEqual(s.poll(code, pollToken), { status: "pending" });
  assert.equal(s.confirm(code, "tok", "a@b.c"), true);
  assert.deepEqual(s.poll(code, pollToken), { status: "ok", customToken: "tok", email: "a@b.c" });
  assert.deepEqual(s.poll(code, pollToken), { status: "expired" });
});

test("wrong poll secret never gets the token", () => {
  const s = createPairStore();
  const { code } = s.start();
  s.confirm(code, "tok");
  assert.deepEqual(s.poll(code, "nope"), { status: "expired" });
});

test("codes expire and cannot be confirmed twice", () => {
  let t = 1000;
  const s = createPairStore({ now: () => t });
  const a = s.start();
  assert.equal(s.confirm(a.code, "one"), true);
  assert.equal(s.confirm(a.code, "two"), false);
  const b = s.start();
  t += PAIR_TTL_MS + 1;
  assert.equal(s.isOpen(b.code), false);
  assert.equal(s.confirm(b.code, "x"), false);
});

test("code is case-insensitive for the phone", () => {
  const s = createPairStore();
  const { code } = s.start();
  assert.equal(s.isOpen(code.toLowerCase()), true);
});
