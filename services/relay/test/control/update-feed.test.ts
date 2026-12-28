import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { namespace, phoneId, phoneSecret, worker } from "../support/gateway-world.ts";
import { FakeBucket } from "../support/fake-bucket.ts";
import { sha256Hex } from "../../src/shared/logic.ts";
import { buildApkObjectName, buildRuntimeApkObjectName, MAX_APK_BYTES, MAX_BUILD, MAX_NOTE_CHARS, MAX_NOTES, parseUpdateFeed, UPDATE_FEED_OBJECT } from "../../src/control/update-feed.ts";

const COMMIT = "a".repeat(40);
const APK = new Uint8Array([80, 75, 3, 4, 9, 9, 9]);
const RUNTIME_APK = new Uint8Array([80, 75, 3, 4, 8, 8, 8, 8]);
const FEED = {
  version: "0.3.61", build: 61, commit: COMMIT, date: "2026-11-23", notes: ["Updates install on the phone"],
  size: APK.byteLength, sha256: "c".repeat(64),
  runtime: { size: RUNTIME_APK.byteLength, sha256: "e".repeat(64) },
  sandboxes: { offline1: { size: APK.byteLength, sha256: "d".repeat(64) } },
};
const BEARER = `Bearer ${phoneId}.${phoneSecret}`;

async function buildFeedWorld() {
  const bucket = new FakeBucket();
  const phoneRows = fixture({ id: phoneId, auth: { secretHash: await sha256Hex(phoneSecret), created: 1 } });
  const env: Record<string, unknown> = { ZONE: "example.test", CONTROL_LABEL: "api", UPDATES: bucket };
  env.PHONE = namespace(() => new PhoneDO(phoneRows.ctx, env));
  return { env, bucket };
}

function ask(env: Record<string, unknown>, path: string, authorization: string | null = BEARER, method = "GET"): Promise<Response> {
  const headers: Record<string, string> = authorization === null ? {} : { Authorization: authorization };
  return worker.fetch(new Request(`https://api.example.test${path}`, { method, headers }), env as never);
}

test("an enrolled phone reads the feed entry the bucket holds, and it is never cached", async () => {
  const { env, bucket } = await buildFeedWorld();
  bucket.put(UPDATE_FEED_OBJECT, JSON.stringify(FEED));
  const res = await ask(env, "/v1/updates/latest");
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("Cache-Control"), "no-store");
  assert.deepEqual(await res.json(), FEED);
});

test("an empty bucket, or a feed entry out of shape, answers no_feed", async () => {
  const { env, bucket } = await buildFeedWorld();
  const empty = await ask(env, "/v1/updates/latest");
  assert.equal(empty.status, 404);
  assert.deepEqual(await empty.json(), { error: "no_feed" });
  for (const stored of ["not json", JSON.stringify({ ...FEED, sha256: "C".repeat(64) }), JSON.stringify({ ...FEED, apk: "https://example.test/a.apk" })]) {
    bucket.put(UPDATE_FEED_OBJECT, stored);
    const res = await ask(env, "/v1/updates/latest");
    assert.equal(res.status, 404, stored);
    assert.deepEqual(await res.json(), { error: "no_feed" });
  }
});

test("an enrolled phone downloads the APK for a build, and a build the bucket lacks is not found", async () => {
  const { env, bucket } = await buildFeedWorld();
  bucket.put(buildApkObjectName(61), APK);
  const res = await ask(env, "/v1/updates/apk/61");
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("Content-Type"), "application/vnd.android.package-archive");
  assert.deepEqual(new Uint8Array(await res.arrayBuffer()), APK);
  assert.equal((await ask(env, "/v1/updates/apk/62")).status, 404);
  assert.deepEqual(bucket.reads, ["apk/receptor-61.apk", "apk/receptor-62.apk"]);
});

test("a build number out of shape is not found and never reaches the bucket", async () => {
  const { env, bucket } = await buildFeedWorld();
  for (const build of ["0", "061", "6.1", "-1", "abc", "", "61/x", String(MAX_BUILD + 1), "99999999999"]) {
    assert.equal((await ask(env, `/v1/updates/apk/${build}`)).status, 404, build);
  }
  assert.deepEqual(bucket.reads, []);
});

test("a phone without the right secret, or with no bearer, is refused before the bucket is read", async () => {
  const { env, bucket } = await buildFeedWorld();
  bucket.put(UPDATE_FEED_OBJECT, JSON.stringify(FEED));
  bucket.put(buildApkObjectName(61), APK);
  for (const authorization of [`Bearer ${phoneId}.${"0".repeat(64)}`, null, "Bearer nonsense"]) {
    for (const path of ["/v1/updates/latest", "/v1/updates/apk/61"]) {
      const res = await ask(env, path, authorization);
      assert.equal(res.status, 401, `${path} ${authorization}`);
      assert.equal(await res.text(), "Unknown phone");
    }
  }
  assert.deepEqual(bucket.reads, []);
});

test("the feed answers only GET", async () => {
  const { env, bucket } = await buildFeedWorld();
  for (const method of ["POST", "PUT", "DELETE"]) {
    assert.equal((await ask(env, "/v1/updates/latest", BEARER, method)).status, 404, method);
    assert.equal((await ask(env, "/v1/updates/apk/61", BEARER, method)).status, 404, method);
  }
  assert.deepEqual(bucket.reads, []);
});

test("an enrolled phone downloads the runtime APK for a build, and bad builds or unauthorised callers are refused", async () => {
  const { env, bucket } = await buildFeedWorld();
  bucket.put(buildRuntimeApkObjectName(61), RUNTIME_APK);
  const res = await ask(env, "/v1/updates/runtime/61");
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("Content-Type"), "application/vnd.android.package-archive");
  assert.equal(res.headers.get("Cache-Control"), "no-store");
  assert.deepEqual(new Uint8Array(await res.arrayBuffer()), RUNTIME_APK);
  assert.equal((await ask(env, "/v1/updates/runtime/62")).status, 404);
  assert.equal((await ask(env, "/v1/updates/runtime/0")).status, 404);
  assert.equal((await ask(env, "/v1/updates/runtime/61", `Bearer ${phoneId}.${"0".repeat(64)}`)).status, 401);
  assert.deepEqual(bucket.reads, ["apk/runtime-61.apk", "apk/runtime-62.apk"]);
});

test("an enrolled phone downloads a sandbox APK without caching", async () => {
  const { env, bucket } = await buildFeedWorld();
  bucket.put("apk/sandbox-offline1-61.apk", APK);
  const response = await ask(env, "/v1/updates/sandbox/offline1/61");
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("Content-Type"), "application/vnd.android.package-archive");
  assert.equal(response.headers.get("Cache-Control"), "no-store");
  assert.deepEqual(new Uint8Array(await response.arrayBuffer()), APK);
  assert.deepEqual(bucket.reads, ["apk/sandbox-offline1-61.apk"]);
});

test("only an enrolled phone can request a sandbox for a known slot and whole build", async () => {
  const { env, bucket } = await buildFeedWorld();
  for (const path of ["unknown/61", "toString/61", "offline1/61.5", "offline1/0", "offline1/61/extra"]) {
    assert.equal((await ask(env, `/v1/updates/sandbox/${path}`)).status, 404);
  }
  assert.equal((await ask(env, "/v1/updates/sandbox/offline1/61", `Bearer ${phoneId}.${"0".repeat(64)}`)).status, 401);
  assert.deepEqual(bucket.reads, []);
});

test("a feed entry with any field, limit, date, note or sandbox entry out of shape is rejected", () => {
  assert.ok(parseUpdateFeed(FEED));
  const validDigest = { size: FEED.size, sha256: FEED.sha256 };
  const { commit: _missingCommit, ...withoutCommit } = FEED;
  const badEntries: [string, unknown][] = [
    ["null", null],
    ["array", []],
    ["missing field", withoutCommit],
    ["extra field", { ...FEED, extra: 1 }],
    ["short version", { ...FEED, version: "0.3" }],
    ["prerelease version", { ...FEED, version: "0.3.61-rc1" }],
    ["non-string version", { ...FEED, version: 3 }],
    ["zero build", { ...FEED, build: 0 }],
    ["fractional build", { ...FEED, build: 61.5 }],
    ["build above max", { ...FEED, build: MAX_BUILD + 1 }],
    ["string build", { ...FEED, build: "61" }],
    ["short commit", { ...FEED, commit: "a".repeat(39) }],
    ["uppercase commit", { ...FEED, commit: "A".repeat(40) }],
    ["invalid calendar date", { ...FEED, date: "2026-02-30" }],
    ["bad date shape", { ...FEED, date: "2026/11/23" }],
    ["non-array notes", { ...FEED, notes: "note" }],
    ["too many notes", { ...FEED, notes: Array(MAX_NOTES + 1).fill("note") }],
    ["empty note", { ...FEED, notes: [""] }],
    ["blank note", { ...FEED, notes: ["   \t"] }],
    ["note over max chars", { ...FEED, notes: ["x".repeat(MAX_NOTE_CHARS + 1)] }],
    ["note over max UTF-16 units", { ...FEED, notes: [`${"x".repeat(MAX_NOTE_CHARS - 1)}😀`] }],
    ["non-string note", { ...FEED, notes: [123] }],
    ["zero size", { ...FEED, size: 0 }],
    ["size above max", { ...FEED, size: MAX_APK_BYTES + 1 }],
    ["non-hex sha256", { ...FEED, sha256: "g".repeat(64) }],
    ["missing runtime", (() => { const { runtime: _runtime, ...rest } = FEED; return rest; })()],
    ["runtime null", { ...FEED, runtime: null }],
    ["runtime array", { ...FEED, runtime: [] }],
    ["runtime missing sha256", { ...FEED, runtime: { size: FEED.size } }],
    ["runtime extra key", { ...FEED, runtime: { ...validDigest, extra: 1 } }],
    ["runtime zero size", { ...FEED, runtime: { ...validDigest, size: 0 } }],
    ["runtime uppercase sha256", { ...FEED, runtime: { ...validDigest, sha256: "C".repeat(64) } }],
    ["missing sandboxes", { ...FEED, sandboxes: undefined }],
    ["sandboxes array", { ...FEED, sandboxes: [] }],
    ["unknown sandbox slot", { ...FEED, sandboxes: { unknown: validDigest } }],
    ["sandbox entry not object", { ...FEED, sandboxes: { offline1: null } }],
    ["sandbox entry missing sha256", { ...FEED, sandboxes: { offline1: { size: FEED.size } } }],
    ["sandbox entry extra key", { ...FEED, sandboxes: { offline1: { ...validDigest, extra: 1 } } }],
    ["sandbox zero size", { ...FEED, sandboxes: { offline1: { ...validDigest, size: 0 } } }],
    ["sandbox oversized", { ...FEED, sandboxes: { offline1: { ...validDigest, size: MAX_APK_BYTES + 1 } } }],
    ["sandbox uppercase sha256", { ...FEED, sandboxes: { offline1: { ...validDigest, sha256: "C".repeat(64) } } }],
  ];
  for (const [label, candidate] of badEntries) {
    assert.equal(parseUpdateFeed(candidate), null, label);
  }
});
