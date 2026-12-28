import { test, type TestContext } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import sandboxProtocol from "../../../../protocol/sandboxes.json";
import relayProtocol from "../../../../protocol/relay.json";
import { buildApkObjectName, buildRuntimeApkObjectName, buildSandboxApkObjectName, isSandboxSlot, MAX_BUILD, parseUpdateFeed, type UpdateFeed, UPDATE_FEED_OBJECT } from "../../src/control/update-feed.ts";

const REPOSITORY_ROOT = new URL("../../../../", import.meta.url).pathname;
const FAKE_CURL = new URL("../support/fake-s3-curl.sh", import.meta.url).pathname;
const SCRIPT = "tools/update-feed.sh";
const COMMIT = "a".repeat(40);
const VERSION = "0.3.61";
const BUILD = 61;
const DATE = "2026-11-23";
const APK = new Uint8Array([80, 75, 3, 4, 9, 9, 9]);
const RUNTIME_APK = new Uint8Array([80, 75, 3, 4, 8, 8, 8, 8]);
const SLOTS = Object.keys(sandboxProtocol.slots).filter(isSandboxSlot);
const REFUSAL_BODY = "<Error><Code>AccessDenied</Code></Error>";

interface FeedInputs {
  dir: string;
  apk: string;
  runtimeApk: string;
  out: string;
}

function buildFeedInputs(t: TestContext): FeedInputs {
  const dir = mkdtempSync(join(tmpdir(), "update-feed-"));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const apk = join(dir, "receptor.apk");
  const runtimeApk = join(dir, "receptor-connection.apk");
  writeFileSync(apk, APK);
  writeFileSync(runtimeApk, RUNTIME_APK);
  for (const slot of SLOTS) writeFileSync(join(dir, relayProtocol.updates.sandboxApkInput.replace("{slot}", slot)), slot);
  return { dir, apk, runtimeApk, out: join(dir, "feed") };
}

function writeFeed(inputs: FeedInputs, overrides: { version?: string; build?: string; commit?: string; date?: string; apk?: string; runtimeApk?: string } = {}): void {
  execFileSync(SCRIPT, [
    "write", overrides.apk ?? inputs.apk, overrides.runtimeApk ?? inputs.runtimeApk, inputs.dir, overrides.version ?? VERSION, overrides.build ?? String(BUILD),
    overrides.commit ?? COMMIT, overrides.date ?? DATE, inputs.out,
  ], { cwd: REPOSITORY_ROOT, stdio: "pipe" });
}

function readWrittenFeed(inputs: FeedInputs): UpdateFeed | null {
  return parseUpdateFeed(JSON.parse(readFileSync(join(inputs.out, UPDATE_FEED_OBJECT), "utf8")));
}

function buildFakeBucketEnv(inputs: FeedInputs, extra: Record<string, string> = {}): NodeJS.ProcessEnv {
  const binDir = join(inputs.dir, "bin");
  if (!existsSync(binDir)) {
    mkdirSync(binDir);
    symlinkSync(FAKE_CURL, join(binDir, "curl"));
  }
  return {
    ...process.env,
    PATH: `${binDir}:${process.env.PATH ?? ""}`,
    UPDATE_FEED_S3_ENDPOINT: "https://s3.example.test",
    UPDATE_FEED_S3_BUCKET: "receptor-updates",
    UPDATE_FEED_S3_REGION: "auto",
    UPDATE_FEED_S3_ACCESS_KEY_ID: "key",
    UPDATE_FEED_S3_SECRET_ACCESS_KEY: "secret",
    FAKE_S3_PUT_LOG: join(inputs.dir, "puts.log"),
    FAKE_S3_DELETE_LOG: join(inputs.dir, "deletes.log"),
    FAKE_S3_REFUSAL_BODY: REFUSAL_BODY,
    ...extra,
  };
}

function uploadFeed(inputs: FeedInputs, env: NodeJS.ProcessEnv): string {
  return execFileSync(SCRIPT, ["upload", inputs.out], { cwd: REPOSITORY_ROOT, env, encoding: "utf8", stdio: "pipe" });
}

function listLoggedObjects(log = ""): string[] {
  return existsSync(log) ? readFileSync(log, "utf8").split("\n").filter((line) => line !== "") : [];
}

function listApkObjects(build = BUILD): string[] {
  return [buildApkObjectName(build), buildRuntimeApkObjectName(build), ...SLOTS.map((slot) => buildSandboxApkObjectName(slot, build))];
}

test("the feed entry and APK objects that CI's script writes are the ones the relay serves", (t) => {
  const inputs = buildFeedInputs(t);
  writeFeed(inputs);
  const written = readWrittenFeed(inputs);
  assert.ok(written);
  assert.equal(written.size, APK.byteLength);
  assert.equal(written.sha256, createHash("sha256").update(APK).digest("hex"));
  assert.deepEqual(written.runtime, { size: RUNTIME_APK.byteLength, sha256: createHash("sha256").update(RUNTIME_APK).digest("hex") });
  assert.deepEqual(written.notes, []);
  assert.deepEqual(Object.keys(written.sandboxes ?? {}).sort(), [...SLOTS].sort());
  for (const slot of SLOTS) {
    const name = buildSandboxApkObjectName(slot, BUILD);
    assert.equal(readFileSync(join(inputs.out, name), "utf8"), slot);
    assert.deepEqual(written.sandboxes?.[slot], { size: slot.length, sha256: createHash("sha256").update(slot).digest("hex") });
  }
  assert.deepEqual(new Uint8Array(readFileSync(join(inputs.out, buildApkObjectName(BUILD)))), APK);
  assert.deepEqual(new Uint8Array(readFileSync(join(inputs.out, buildRuntimeApkObjectName(BUILD)))), RUNTIME_APK);
});

test("write takes no note, so no commit text can reach the feed", (t) => {
  const inputs = buildFeedInputs(t);
  assert.throws(() => execFileSync(SCRIPT, [
    "write", inputs.apk, inputs.runtimeApk, inputs.dir, VERSION, String(BUILD), COMMIT, DATE, "Offer Give up this address", inputs.out,
  ], { cwd: REPOSITORY_ROOT, stdio: "pipe" }));
  assert.equal(existsSync(join(inputs.out, UPDATE_FEED_OBJECT)), false);
});

test("write refuses a version, build, commit, date or APK the relay would reject, and writes no feed", (t) => {
  const inputs = buildFeedInputs(t);
  const emptyApk = join(inputs.dir, "empty.apk");
  writeFileSync(emptyApk, "");
  const refused: [string, Parameters<typeof writeFeed>[1]][] = [
    ["short version", { version: "0.3" }],
    ["build over the limit", { build: String(MAX_BUILD + 1) }],
    ["build too long for a number", { build: "9".repeat(30) }],
    ["uppercase commit", { commit: "A".repeat(40) }],
    ["date not on the calendar", { date: "2026-02-30" }],
    ["empty APK", { apk: emptyApk }],
    ["empty runtime APK", { runtimeApk: emptyApk }],
  ];
  for (const [label, overrides] of refused) {
    assert.throws(() => writeFeed(inputs, overrides), label);
    assert.equal(existsSync(join(inputs.out, UPDATE_FEED_OBJECT)), false, label);
  }
});

test("upload puts every APK before latest.json", (t) => {
  const inputs = buildFeedInputs(t);
  writeFeed(inputs);
  const env = buildFakeBucketEnv(inputs);
  uploadFeed(inputs, env);
  const uploaded = listLoggedObjects(env.FAKE_S3_PUT_LOG);
  assert.equal(uploaded.at(-1), UPDATE_FEED_OBJECT);
  assert.deepEqual(uploaded.slice(0, -1).sort(), listApkObjects().sort());
});

test("upload fails and leaves everything out when the bucket already names this build or a later one", (t) => {
  const inputs = buildFeedInputs(t);
  writeFeed(inputs);
  for (const published of [BUILD, BUILD + 1]) {
    const env = buildFakeBucketEnv(inputs, { FAKE_S3_PUBLISHED_BUILD: String(published) });
    assert.throws(
      () => uploadFeed(inputs, env),
      (error: { stderr?: Buffer | string }) => /is already published/.test(String(error.stderr ?? "")),
    );
    assert.deepEqual(listLoggedObjects(env.FAKE_S3_PUT_LOG), [], String(published));
    assert.deepEqual(listLoggedObjects(env.FAKE_S3_DELETE_LOG), [], String(published));
  }
});

test("a refused upload prints the bucket's answer and never puts latest.json", (t) => {
  const inputs = buildFeedInputs(t);
  writeFeed(inputs);
  const env = buildFakeBucketEnv(inputs, { FAKE_S3_REFUSED_OBJECT: buildApkObjectName(BUILD) });
  assert.throws(
    () => uploadFeed(inputs, env),
    (error: { stderr?: Buffer | string }) => String(error.stderr ?? "").includes(REFUSAL_BODY),
  );
  assert.equal(listLoggedObjects(env.FAKE_S3_PUT_LOG).includes(UPDATE_FEED_OBJECT), false);
});

test("after a publish, upload deletes the APKs of builds older than the one the feed named before", (t) => {
  const inputs = buildFeedInputs(t);
  writeFeed(inputs);
  const previous = BUILD - 2;
  const unrelated = ["apk/readme.txt", "apk/receptor-latest.apk", "apk/sandbox-unknown-3.apk"];
  const listed = [...listApkObjects(BUILD - 4), ...listApkObjects(BUILD - 3), ...listApkObjects(previous), ...listApkObjects(BUILD), ...unrelated];
  const env = buildFakeBucketEnv(inputs, { FAKE_S3_PUBLISHED_BUILD: String(previous), FAKE_S3_LISTED_OBJECTS: listed.join("\n") });
  assert.match(uploadFeed(inputs, env), /deleted 20 APKs older than build 59/);
  assert.deepEqual(listLoggedObjects(env.FAKE_S3_DELETE_LOG).sort(), [...listApkObjects(BUILD - 4), ...listApkObjects(BUILD - 3)].sort());
  assert.equal(listLoggedObjects(env.FAKE_S3_PUT_LOG).at(-1), UPDATE_FEED_OBJECT);
});

test("a first publish deletes nothing", (t) => {
  const inputs = buildFeedInputs(t);
  writeFeed(inputs);
  const listed = listApkObjects(BUILD - 4).join("\n");
  const env = buildFakeBucketEnv(inputs, { FAKE_S3_LISTED_OBJECTS: listed });
  uploadFeed(inputs, env);
  assert.deepEqual(listLoggedObjects(env.FAKE_S3_DELETE_LOG), []);
});
