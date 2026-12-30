"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const { mergeAuthenticatedRoleClaim, TARGET_ROLE_CLAIM } = require("./claims_helper");
const { runBackfill } = require("./backfill_role_claim");

test("mergeAuthenticatedRoleClaim adds role while preserving existing claims", () => {
  const res = mergeAuthenticatedRoleClaim({ tier: "beta", betaFlag: true });
  assert.equal(res.changed, true);
  assert.deepEqual(res.claims, {
    tier: "beta",
    betaFlag: true,
    role: TARGET_ROLE_CLAIM,
  });
});

test("mergeAuthenticatedRoleClaim skips when role=authenticated already present", () => {
  const res = mergeAuthenticatedRoleClaim({ role: "authenticated", custom: "x" });
  assert.equal(res.changed, false);
  assert.deepEqual(res.claims, { role: "authenticated", custom: "x" });
});

test("runBackfill paginates, skips already-claimed users, preserves claims, and reports errors", async () => {
  const written = [];
  const pages = [
    {
      users: [
        { uid: "u1", customClaims: { existing: 1 } },
        { uid: "u2", customClaims: { role: "authenticated", keep: true } },
      ],
      pageToken: "p2",
    },
    {
      users: [
        { uid: "u3", customClaims: null },
        { uid: "u4-fail", customClaims: {} },
      ],
      pageToken: undefined,
    },
  ];
  let idx = 0;
  const fakeAuth = {
    async listUsers() {
      return pages[idx++];
    },
    async setCustomUserClaims(uid, claims) {
      if (uid === "u4-fail") throw new Error("quota exceeded");
      written.push({ uid, claims });
    },
  };
  const logs = [];
  const summary = await runBackfill({
    auth: fakeAuth,
    dryRun: false,
    logger: { log: (m) => logs.push(m), error: (m) => logs.push(m) },
  });

  assert.equal(summary.scanned, 4);
  assert.equal(summary.updated, 2);
  assert.equal(summary.skipped, 1);
  assert.equal(summary.failed, 1);
  assert.deepEqual(written, [
    { uid: "u1", claims: { existing: 1, role: "authenticated" } },
    { uid: "u3", claims: { role: "authenticated" } },
  ]);
});

test("runBackfill dry-run never calls setCustomUserClaims", async () => {
  let writes = 0;
  const fakeAuth = {
    async listUsers() {
      return { users: [{ uid: "u1", customClaims: {} }], pageToken: undefined };
    },
    async setCustomUserClaims() {
      writes += 1;
    },
  };
  const summary = await runBackfill({
    auth: fakeAuth,
    dryRun: true,
    logger: { log() {}, error() {} },
  });
  assert.equal(writes, 0);
  assert.equal(summary.scanned, 1);
  assert.equal(summary.updated, 1);
  assert.equal(summary.skipped, 0);
  assert.equal(summary.failed, 0);
});
