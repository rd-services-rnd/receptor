import { decodePkcs8Base64 } from "../../src/shared/es256.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  APNS_EXPIRATION_SECONDS, APNS_FETCH_TIMEOUT_MS, createApnsSender, parseApnsConfig,
} from "../../src/phone/apns.ts";
import { APNS_TOKEN_TTL_MS, importApnsSigningKey } from "../../src/phone/apns-token.ts";
import { makeApnsTestKeys } from "../support/apns-keys.ts";
import { ApnsEnvironment, parsePushTokenRegistration, WakeKind } from "../../src/phone/push-token.ts";

const TEAM_ID = "AB12CD34EF";
const KEY_ID = "1234567890";
const TOPIC = "app.receptor.ios";
const DEVICE_TOKEN = "AaBbCcDd".repeat(8);
const PHONE_ID = "0123456789ab";
const SENT_AT_MS = 1_700_000_000_123;
const signTestToken = async () => ({ token: "test-jwt", issuedAtMs: Date.now() });

async function captureWarnings(run: () => Promise<void> | void): Promise<string[]> {
  const warn = console.warn;
  const messages: string[] = [];
  console.warn = (...args: unknown[]) => { messages.push(args.map((arg) => String(arg)).join(" ")); };
  try { await run(); } finally { console.warn = warn; }
  return messages;
}

test("parseApnsConfig handles unset, valid, and invalid configurations", async () => {
  const keys = await makeApnsTestKeys();
  const warnings = await captureWarnings(() => {
    assert.deepEqual(parseApnsConfig({}), { kind: "unset" });
    assert.deepEqual(parseApnsConfig({ APNS_ENVIRONMENT: "sandbox", APNS_TOPIC: TOPIC, APNS_TEAM_ID: "", APNS_KEY_ID: "", APNS_PRIVATE_KEY: "" }), { kind: "unset" });
  });
  assert.deepEqual(warnings, []);

  const sandbox = parseApnsConfig({ APNS_ENVIRONMENT: "sandbox", APNS_TEAM_ID: TEAM_ID, APNS_KEY_ID: KEY_ID, APNS_TOPIC: `  ${TOPIC}  `, APNS_PRIVATE_KEY: keys.pem });
  assert.equal(sandbox.kind, "configured");
  if (sandbox.kind === "configured") {
    assert.equal(sandbox.config.topic, TOPIC);
  }

  const production = parseApnsConfig({ APNS_ENVIRONMENT: "production", APNS_TEAM_ID: TEAM_ID, APNS_KEY_ID: KEY_ID, APNS_TOPIC: TOPIC, APNS_PRIVATE_KEY: keys.rawBase64 });
  assert.equal(production.kind, "configured");
  if (production.kind === "configured") assert.equal(production.config.topic, TOPIC);

  const base = { APNS_ENVIRONMENT: "sandbox", APNS_TEAM_ID: TEAM_ID, APNS_KEY_ID: KEY_ID, APNS_TOPIC: TOPIC, APNS_PRIVATE_KEY: keys.rawBase64 };
  const invalidCases = [
    { ...base, APNS_ENVIRONMENT: "staging" },
    { ...base, APNS_TEAM_ID: "SHORT" },
    { ...base, APNS_KEY_ID: "BAD-KEY-ID" },
    { ...base, APNS_TOPIC: "   " },
    { ...base, APNS_TOPIC: "bad topic" },
    { ...base, APNS_TOPIC: "a".repeat(256) },
    { ...base, APNS_PRIVATE_KEY: "" },
    { ...base, APNS_PRIVATE_KEY: "not-base64!" },
    { ...base, APNS_PRIVATE_KEY: "-----BEGIN EC PRIVATE KEY-----\nAAAA\n-----END EC PRIVATE KEY-----" },
  ];
  const invalidWarnings = await captureWarnings(() => {
    for (const env of invalidCases) assert.deepEqual(parseApnsConfig(env), { kind: "invalid" });
  });
  assert.deepEqual(invalidWarnings, Array(invalidCases.length).fill("APNs configuration unreadable"));
});

test("importApnsSigningKey imports PEM and raw base64 PKCS#8 keys and rejects invalid key bytes without leaking", async () => {
  const keys = await makeApnsTestKeys();
  assert.ok(await importApnsSigningKey(decodePkcs8Base64(keys.pem)!));
  assert.ok(await importApnsSigningKey(decodePkcs8Base64(keys.rawBase64)!));

  const p384 = (await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-384" }, true, ["sign", "verify"])) as CryptoKeyPair;
  const p384Base64 = Buffer.from(await crypto.subtle.exportKey("pkcs8", p384.privateKey)).toString("base64");
  const ed = (await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"])) as CryptoKeyPair;
  const edBase64 = Buffer.from(await crypto.subtle.exportKey("pkcs8", ed.privateKey)).toString("base64");
  const badBytes = Buffer.from("secret-key-bytes-must-not-leak").toString("base64");

  const warnings = await captureWarnings(async () => {
    for (const input of [p384Base64, edBase64, badBytes]) {
      assert.equal(await importApnsSigningKey(decodePkcs8Base64(input)!), null);
    }
  });
  assert.deepEqual(warnings, Array(3).fill("APNs signing key unreadable"));
});

test("createApnsSender asks for the shared token again only once it is 50 minutes old, and sends nothing without one", async () => {
  let now = 1_700_000_000_000;
  let asked = 0;
  let canSign = true;
  const authHeaders: (string | null)[] = [];
  const sender = createApnsSender({ topic: TOPIC }, async () => canSign ? { token: `jwt-${++asked}`, issuedAtMs: now } : null, {
    nowMs: () => now,
    fetch: async (_url, init) => {
      authHeaders.push(new Headers(init?.headers).get("authorization"));
      return new Response(null, { status: 200 });
    },
  });
  const req = { deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "wake-1", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS };
  assert.deepEqual(await sender.send(req), { kind: "sent", uniqueId: null });
  now += APNS_TOKEN_TTL_MS - 1;
  assert.deepEqual(await sender.send(req), { kind: "sent", uniqueId: null });
  now += 1;
  assert.deepEqual(await sender.send(req), { kind: "sent", uniqueId: null });
  now += APNS_TOKEN_TTL_MS;
  canSign = false;
  assert.deepEqual(await sender.send(req), { kind: "failed", status: null, reason: null });
  assert.deepEqual(authHeaders, ["bearer jwt-1", "bearer jwt-1", "bearer jwt-2"]);
});

test("createApnsSender builds background and alert headers, payloads, and handles APNs status codes safely", async () => {
  const keys = await makeApnsTestKeys();
  const parsed = parseApnsConfig({ APNS_ENVIRONMENT: "sandbox", APNS_TEAM_ID: TEAM_ID, APNS_KEY_ID: KEY_ID, APNS_TOPIC: TOPIC, APNS_PRIVATE_KEY: keys.pem });
  assert.equal(parsed.kind, "configured");
  if (parsed.kind !== "configured") return;

  const calls: Array<{ url: string; headers: Headers; body: unknown }> = [];
  const queue: Array<() => Promise<Response>> = [
    async () => new Response(null, { status: 200 }),
    async () => new Response(null, { status: 200 }),
    async () => new Response(JSON.stringify({ reason: "Unregistered" }), { status: 410 }),
    async () => new Response(JSON.stringify({ reason: "BadDeviceToken" }), { status: 400 }),
    async () => new Response(JSON.stringify({ reason: "Unregistered" }), { status: 400 }),
    async () => new Response(JSON.stringify({ reason: "TopicDisallowed" }), { status: 400 }),
    async () => new Response(JSON.stringify({ reason: "InternalServerError" }), { status: 500 }),
    async () => new Response(JSON.stringify({ reason: "TooManyRequests" }), { status: 429 }),
    async () => { throw new Error(`connect failed to https://api.sandbox.push.apple.com/3/device/${DEVICE_TOKEN}`); },
  ];

  const now = 1_700_000_000_000;
  const sender = createApnsSender(parsed.config, signTestToken, {
    nowMs: () => now,
    fetch: async (url, init) => {
      calls.push({ url: String(url), headers: new Headers(init?.headers), body: JSON.parse(String(init?.body)) });
      return queue.shift()!();
    },
  });

  const warnings = await captureWarnings(async () => {
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w1", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "sent", uniqueId: null });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w2", wakeKind: WakeKind.Alert, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "sent", uniqueId: null });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w3", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "invalid-token", status: 410, reason: "Unregistered" });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w4", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "invalid-token", status: 400, reason: "BadDeviceToken" });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w5", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "invalid-token", status: 400, reason: "Unregistered" });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w6", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "failed", status: 400, reason: "TopicDisallowed" });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w7", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "failed", status: 500, reason: "InternalServerError" });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w8", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "throttled", reason: "TooManyRequests" });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w9", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "failed", status: null, reason: null });
  });

  assert.equal(calls[0].url, `https://api.sandbox.push.apple.com/3/device/${DEVICE_TOKEN}`);
  assert.equal(calls[0].headers.get("apns-topic"), TOPIC);
  assert.equal(calls[0].headers.get("apns-push-type"), "background");
  assert.equal(calls[0].headers.get("apns-priority"), "5");
  assert.equal(calls[0].headers.get("apns-expiration"), String(1_700_000_000 + APNS_EXPIRATION_SECONDS));
  assert.equal(calls[0].headers.get("apns-collapse-id"), null);
  assert.deepEqual(calls[0].body, { aps: { "content-available": 1 }, wake: "w1", wakeKind: "background", sentAtMs: SENT_AT_MS });

  assert.equal(calls[1].headers.get("apns-push-type"), "alert");
  assert.equal(calls[1].headers.get("apns-priority"), "10");
  assert.equal(calls[1].headers.get("apns-collapse-id"), `wake-${PHONE_ID}`);
  assert.deepEqual(calls[1].body, {
    aps: {
      alert: { title: "Receptor", body: "An AI app is waiting to reach your iPhone. Open Receptor to connect." },
      sound: "default",
      "mutable-content": 1,
      "content-available": 1,
    },
    wake: "w2",
    wakeKind: "alert",
    sentAtMs: SENT_AT_MS,
  });

  assert.equal(warnings.length, 4);
  for (const line of warnings) {
    assert.ok(!line.includes(DEVICE_TOKEN));
    assert.ok(!line.includes(keys.rawBase64.slice(0, 16)));
  }
  assert.match(warnings[0], /400.*TopicDisallowed/);
  assert.match(warnings[1], /500.*InternalServerError/);
  assert.match(warnings[2], /429.*TooManyRequests/);
  assert.match(warnings[3], /status=none/);
});

test("each APNs call carries a bounded timeout, a hung call ends as failed, and an unreadable reply body is logged without its contents", async () => {
  const keys = await makeApnsTestKeys();
  const parsed = parseApnsConfig({ APNS_ENVIRONMENT: "sandbox", APNS_TEAM_ID: TEAM_ID, APNS_KEY_ID: KEY_ID, APNS_TOPIC: TOPIC, APNS_PRIVATE_KEY: keys.pem });
  assert.ok(parsed.kind === "configured");
  assert.equal(APNS_FETCH_TIMEOUT_MS, 10_000);
  const signals: (AbortSignal | null | undefined)[] = [];
  const replies: Array<(signal: AbortSignal) => Promise<Response>> = [
    async () => new Response(`not json ${DEVICE_TOKEN}`, { status: 410 }),
    (signal) => new Promise((_, reject) => {
      const holdLoopOpen = setTimeout(() => {}, 5_000);
      signal.addEventListener("abort", () => { clearTimeout(holdLoopOpen); reject(signal.reason); });
    }),
  ];
  const sender = createApnsSender(parsed.config, signTestToken, {
    timeoutMs: 20,
    fetch: async (_url, init) => { signals.push(init?.signal); return replies.shift()!(init!.signal!); },
  });
  const warnings = await captureWarnings(async () => {
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w1", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "invalid-token", status: 410, reason: null });
    assert.deepEqual(await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w2", wakeKind: WakeKind.Alert, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS }), { kind: "failed", status: null, reason: null });
  });
  assert.equal(signals.length, 2);
  assert.ok(signals.every((signal) => signal instanceof AbortSignal));
  assert.deepEqual(warnings, ["APNs reply body unreadable", "APNs push failed: status=none reason=network"]);
});

test("parsePushTokenRegistration enforces strict boundary validation", () => {
  const valid = { platform: "ios", apnsToken: DEVICE_TOKEN, apnsEnv: "sandbox", bundleId: `  ${TOPIC}  ` };
  assert.deepEqual(parsePushTokenRegistration(valid), { platform: "ios", apnsToken: DEVICE_TOKEN.toLowerCase(), apnsEnv: ApnsEnvironment.Sandbox, bundleId: TOPIC });
  const maxToken = "ab".repeat(128);
  assert.deepEqual(parsePushTokenRegistration({ platform: "ios", apnsToken: maxToken, apnsEnv: "production", bundleId: TOPIC }), {
    platform: "ios", apnsToken: maxToken, apnsEnv: ApnsEnvironment.Production, bundleId: TOPIC,
  });

  const invalidInputs = [
    null, [], "string",
    { platform: "ios", apnsToken: DEVICE_TOKEN, apnsEnv: "sandbox" },
    { ...valid, extra: 1 },
    { ...valid, platform: "android" },
    { ...valid, apnsToken: "a".repeat(62) },
    { ...valid, apnsToken: "a".repeat(65) },
    { ...valid, apnsToken: "a".repeat(258) },
    { ...valid, apnsToken: "z".repeat(64) },
    { ...valid, apnsEnv: "dev" },
    { ...valid, bundleId: "" },
    { ...valid, bundleId: "   " },
    { ...valid, bundleId: "app receptor" },
    { ...valid, bundleId: "a".repeat(256) },
    { ...valid, bundleId: "app.\u00e9" },
  ];
  for (const input of invalidInputs) {
    assert.equal(parsePushTokenRegistration(input), null);
  }
});

test("one sender routes each stored registration to its own APNs host", async () => {
  const keys = await makeApnsTestKeys();
  const parsed = parseApnsConfig({ APNS_ENVIRONMENT: "production", APNS_TEAM_ID: TEAM_ID, APNS_KEY_ID: KEY_ID, APNS_TOPIC: TOPIC, APNS_PRIVATE_KEY: keys.pem });
  assert.equal(parsed.kind, "configured");
  if (parsed.kind !== "configured") return;
  const hosts: string[] = [];
  const sender = createApnsSender(parsed.config, signTestToken, {
    fetch: async url => {
      hosts.push(new URL(String(url)).hostname);
      return new Response(null, { status: 200 });
    },
  });
  const withoutEnvironment = { platform: "ios", apnsToken: DEVICE_TOKEN, bundleId: TOPIC };
  assert.equal(parsePushTokenRegistration(withoutEnvironment), null);
  assert.equal(parsePushTokenRegistration({ ...withoutEnvironment, apnsEnv: null }), null);
  for (const row of [{ ...withoutEnvironment, apnsEnv: "production" }, { ...withoutEnvironment, apnsEnv: "sandbox" }]) {
    const token = parsePushTokenRegistration(row);
    assert.ok(token);
    const request = { deviceToken: token.apnsToken, apnsEnv: token.apnsEnv, wakeId: "wake", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS };
    assert.equal((await sender.send(request)).kind, "sent");
  }
  assert.deepEqual(hosts, ["api.push.apple.com", "api.sandbox.push.apple.com"]);
});

test("Apple's unique id is read from an accepted push when Apple gives one", async () => {
  const replies = [new Response(null, { status: 200, headers: { "apns-unique-id": "0a1b2c3d-0000-4000-8000-000000000001" } }), new Response(null, { status: 200, headers: { "apns-unique-id": "not an id" } })];
  const sender = createApnsSender({ topic: TOPIC }, signTestToken, { fetch: async () => replies.shift()! });
  const req = { deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "w1", wakeKind: WakeKind.Background, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS };
  assert.deepEqual(await sender.send(req), { kind: "sent", uniqueId: "0a1b2c3d-0000-4000-8000-000000000001" });
  assert.deepEqual(await sender.send(req), { kind: "sent", uniqueId: null });
});

test("an unexpected Apple reason cannot put a phone id or token in logs or history", async () => {
  for (const reason of [PHONE_ID, DEVICE_TOKEN, "failure " + PHONE_ID]) {
    const sender = createApnsSender({ topic: TOPIC }, signTestToken, { fetch: async () => Response.json({ reason }, { status: 500 }) });
    const warnings = await captureWarnings(async () => {
      const result = await sender.send({ deviceToken: DEVICE_TOKEN, apnsEnv: ApnsEnvironment.Sandbox, wakeId: "wake",
        wakeKind: WakeKind.LiveActivity, phoneId: PHONE_ID, sentAtMs: SENT_AT_MS });
      assert.deepEqual(result, { kind: "failed", status: 500, reason: null });
    });
    assert.deepEqual(warnings, ["APNs push failed: status=500 reason=unknown"]);
  }
});
