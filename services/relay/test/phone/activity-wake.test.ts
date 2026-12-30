import { forwardToOwnedPhone } from "../../src/gateway/gateway-forward.ts";
import { GatewayPurpose } from "../../src/gateway/gateway-frame.ts";
import { type ApnsSendResult, buildApnsPayload, createApnsSender } from "../../src/phone/apns.ts";
import { ApnsEnvironment, WakeKind } from "../../src/phone/push-token.ts";
import assert from "node:assert/strict";
import { test } from "node:test";
import { setupWakeWorld } from "../support/wake-world.ts";
import { buildWorld, phoneId, phoneSecret, worker } from "../support/gateway-world.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";

const registration = { platform: "ios", activityToken: "AB".repeat(160), apnsEnv: "production", bundleId: "example.app" };
const url = "https://api.example.test/v1/phone/activity-token";
const authorization = "Bearer " + phoneId + "." + phoneSecret;

test("only the enrolled phone can register or remove its activity token", async () => {
  const { env, phoneRows } = await buildWorld();
  const send = (method: string, body?: unknown, auth = authorization) => worker.fetch(new Request(url, {
    method, headers: { authorization: auth }, body: JSON.stringify(body),
  }), env as never);
  for (const method of ["PUT", "DELETE"]) {
    assert.equal((await send(method, registration, "Bearer " + phoneId + "." + "ff".repeat(32))).status, 401);
  }
  for (const invalid of [{ extra: true }, { platform: "android" }, { bundleId: "" }, { apnsEnv: "test" },
    { activityToken: "ABC" }, { activityToken: "zz" }, { activityToken: "" }, { activityToken: undefined }]) {
    assert.equal((await send("PUT", { ...registration, ...invalid })).status, 400);
  }
  assert.equal((await send("PUT", registration)).status, 204);
  assert.deepEqual(phoneRows.rows.get(StorageKey.ActivityToken), { ...registration, activityToken: registration.activityToken.toLowerCase() });
  assert.equal((await send("DELETE")).status, 204);
  assert.equal(phoneRows.rows.has(StorageKey.ActivityToken), false);
  await send("PUT", registration);
  await worker.fetch(new Request(url.split("/activity-token")[0], { method: "DELETE", headers: { authorization } }), env as never);
  assert.equal(phoneRows.rows.has(StorageKey.ActivityToken), false);
});

test("overlapping calls share one start, one alert at eight seconds and time out at twenty", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  const at = world.clock.nowMs;
  const calls = [world.mcpRequest(), world.mcpRequest()];
  await world.clock.advanceBy(7999);
  assert.deepEqual(world.pushes.map(p => p.wakeKind), ["liveactivity"]);
  await world.clock.advanceBy(1);
  assert.deepEqual(world.pushes.map(p => [p.wakeKind, p.sentAtMs - at]), [["liveactivity", 0], ["alert", 8000]]);
  await world.clock.advanceBy(12000);
  for (const call of calls) assert.equal((await call).status, 503);
});

const accepted = { kind: "sent", uniqueId: "response" } as const;
const refused = { kind: "invalid-token", status: 410, reason: "Unregistered" } as const;
type World = Awaited<ReturnType<typeof setupWakeWorld>>;

function kinds(world: World) {
  return world.pushes.map(push => push.wakeKind);
}

function listedCall(world: World, purpose = GatewayPurpose.DeviceSet) {
  return forwardToOwnedPhone(world.env as never, phoneId, "user_owner1", "POST", new URL("https://mcp.gateway.test/mcp"), {}, "", purpose);
}

test("a phone without an activity token still gets exactly the old pushes and timings", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const at = world.clock.nowMs;
  const request = world.mcpRequest();
  await world.clock.advanceBy(20000);
  assert.equal((await request).status, 503);
  assert.deepEqual(world.pushes.map(p => [p.wakeKind, p.sentAtMs - at]), [["background", 0], ["alert", 6000]]);
});

test("a file link cannot start a visible activity", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  const request = listedCall(world, GatewayPurpose.FileLink);
  await world.clock.advanceBy(20000);
  await request;
  assert.deepEqual(kinds(world), ["background"]);
});

test("the phone can connect during the start and each queued call runs once without fallback", async t => {
  const pending = Promise.withResolvers<ApnsSendResult>();
  const world = await setupWakeWorld({ apnsResult: () => pending.promise });
  t.after(world.restore);
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  const first = world.mcpRequest();
  await world.clock.advanceBy(5500);
  const second = world.mcpRequest();
  await world.clock.settle();
  const { received } = await world.connectPhone();
  pending.resolve({ kind: "failed", status: 500, reason: "InternalServerError" });
  await world.clock.advanceBy(20000);
  assert.equal((await first).status, 200);
  assert.equal((await second).status, 200);
  assert.equal((await world.mcpRequest()).status, 200);
  assert.equal(received.filter(frame => (frame as { t: string }).t === "req").length, 3);
  assert.deepEqual(kinds(world), ["liveactivity"]);
});

for (const rotated of [true, false]) {
  test("refusal falls back to silent then alert for the same call and protects a replacement: " + rotated, async t => {
    const pending = Promise.withResolvers<ApnsSendResult>();
    const world = await setupWakeWorld({ apnsResult: p => p.wakeKind === WakeKind.LiveActivity ? pending.promise : accepted });
    t.after(world.restore);
    world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
    const request = world.mcpRequest();
    await world.clock.advanceBy(500);
    const replacement = { ...registration, activityToken: "cd".repeat(64) };
    if (rotated) world.phoneRows.rows.set(StorageKey.ActivityToken, replacement);
    pending.resolve(refused);
    await world.clock.advanceBy(5999);
    assert.deepEqual(kinds(world), ["liveactivity", "background"]);
    assert.deepEqual(world.phoneRows.rows.get(StorageKey.ActivityToken), rotated ? replacement : undefined);
    await world.clock.advanceBy(1);
    assert.deepEqual(kinds(world), ["liveactivity", "background", "alert"]);
    assert.equal(new Set(world.pushes.map(p => p.wakeId)).size, 1);
    await world.connectPhone();
    assert.equal((await request).status, 200);
  });
}

for (const result of [
  { kind: "failed", status: 500, reason: "InternalServerError" },
  { kind: "failed", status: null, reason: null },
  { kind: "throttled", reason: "TooManyRequests" },
] as const) {
  test("start failure alerts immediately once and keeps the answer: " + result.reason, async t => {
    const world = await setupWakeWorld({ apnsResult: p => p.wakeKind === WakeKind.LiveActivity ? result : accepted });
    t.after(world.restore);
    world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
    const first = listedCall(world);
    await world.clock.settle();
    assert.deepEqual(kinds(world), ["liveactivity", "alert"]);
    await world.clock.advanceBy(20000);
    await first;
    const call = (await world.phoneObj.listConnectionRecords("user_owner1")).find(entry => entry.kind === "call");
    assert.equal(call?.wakePushes?.liveactivity?.apnsStatus, result.kind === "throttled" ? 429 : result.status);
    assert.equal(call?.wakePushes?.liveactivity?.apnsReason, result.reason);
    assert.equal(call?.wakePushes?.alert?.apnsStatus, 200);
    assert.ok(!JSON.stringify(call).includes(registration.activityToken.toLowerCase()));
    const next = world.mcpRequest();
    await world.clock.advanceBy(20000);
    await next;
    assert.deepEqual(kinds(world), ["liveactivity", "alert", result.kind === "throttled" ? "background" : "liveactivity"]);
    if (result.kind === "throttled") {
      await world.clock.advanceBy(900000 - 40000);
      const later = world.mcpRequest();
      await world.clock.advanceBy(20000);
      await later;
      assert.equal(world.pushes.at(-1)?.wakeKind, "liveactivity");
    }
  });
}

test("twenty starts in a rolling hour switch the next call to the ordinary path", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  const now = world.clock.nowMs;
  world.phoneRows.rows.set(StorageKey.ActivityLimit, { starts: Array.from({ length: 19 }, (_, i) => now - 3500000 + i) });
  for (const expected of ["liveactivity", "background", "liveactivity"]) {
    const call = world.mcpRequest();
    await world.clock.settle();
    assert.equal(world.pushes.at(-1)?.wakeKind, expected);
    await world.clock.advanceBy(20000);
    await call;
    if (expected === "background") await world.clock.advanceBy(60000);
  }
  assert.equal(kinds(world).filter(kind => kind === "alert").length, 1);
});

test("the trusted topic, environment, deadline and complete activity payload reach the APNs boundary", async () => {
  const sentAtMs = 1700000000123;
  for (const apnsEnv of Object.values(ApnsEnvironment)) {
    const sender = createApnsSender({ topic: "trusted.app" }, async () => ({ token: "test", issuedAtMs: sentAtMs }), {
      nowMs: () => sentAtMs + 1200,
      fetch: async (address, init) => {
        const host = apnsEnv === "sandbox" ? "api.sandbox.push.apple.com" : "api.push.apple.com";
        assert.equal(String(address), "https://" + host + "/3/device/" + registration.activityToken);
        const headers = new Headers(init?.headers);
        assert.equal(headers.get("apns-topic"), "trusted.app.push-type.liveactivity");
        assert.equal(headers.get("apns-priority"), "10");
        assert.equal(headers.get("apns-push-type"), "liveactivity");
        assert.equal(headers.get("apns-expiration"), "1700000020");
        assert.deepEqual(JSON.parse(String(init?.body)), { aps: {
          timestamp: 1700000000, event: "start", "attributes-type": "WakeAttributes",
          attributes: { wakeId: "wake", sentAtMs, deadlineMs: sentAtMs + 20000 },
          "content-state": { phase: "connecting" }, "input-push-token": 1, "stale-date": 1700000020,
          alert: { title: "Receptor", body: "An AI app is waiting to reach your iPhone. Open Receptor to connect." },
        } });
        return Response.json({ reason: "DeviceTokenNotForTopic" }, { status: 400 });
      },
    });
    const result = await sender.send({ deviceToken: registration.activityToken, apnsEnv, wakeId: "wake", phoneId, sentAtMs, wakeKind: WakeKind.LiveActivity });
    assert.equal(result.kind, "invalid-token");
  }
});

test("a ready card starts with its final words in the alert and on the card", () => {
  const sentAtMs = 1700000000123;
  const deadlineMs = sentAtMs + 600000;
  assert.deepEqual(buildApnsPayload("wake", WakeKind.LiveActivity, sentAtMs, deadlineMs, "Claude"), { aps: {
    timestamp: 1700000000, event: "start", "attributes-type": "WakeAttributes",
    attributes: { wakeId: "wake", sentAtMs, deadlineMs },
    "content-state": { phase: "connected", agentName: "Claude" }, "input-push-token": 1, "stale-date": 1700000600,
    alert: { title: "Claude is connected", body: "Tap to ask your first question." },
  } });
});

test("the activity start uses its own token and keeps the Apple receipt without a device token", async t => {
  const world = await setupWakeWorld({ hasIosToken: false, apnsResult: () => accepted });
  t.after(world.restore);
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  const call = listedCall(world);
  await world.clock.advanceBy(20000);
  await call;
  assert.deepEqual(kinds(world), ["liveactivity"]);
  assert.equal(world.pushes[0].deviceToken, registration.activityToken.toLowerCase());
  assert.equal(world.pushes[0].apnsEnv, ApnsEnvironment.Production);
  const record = (await world.phoneObj.listConnectionRecords("user_owner1")).find(entry => entry.kind === "call");
  assert.equal(record?.wakePushes?.liveactivity?.apnsUniqueId, accepted.uniqueId);
  assert.equal(record?.wakePushes?.liveactivity?.apnsStatus, 200);
});

test("removing the phone from the account drops its activity token", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  await world.phoneObj.releaseOwner("user_owner1");
  assert.equal(world.phoneRows.rows.has(StorageKey.ActivityToken), false);
});

test("connection during the activity grace period cancels escalation", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  const call = world.mcpRequest();
  await world.clock.advanceBy(7999);
  await world.connectPhone();
  await world.clock.advanceBy(12001);
  assert.equal((await call).status, 200);
  assert.deepEqual(kinds(world), ["liveactivity"]);
});

test("late callers share a fresh start after the first deadline and retain their own deadline", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const now = world.clock.nowMs;
  world.phoneRows.rows.set(StorageKey.ActivityToken, registration);
  const first = world.mcpRequest();
  await world.clock.advanceBy(15000);
  let answers = 0;
  const later = [world.mcpRequest(), world.mcpRequest()].map(call => call.then(response => {
    answers++;
    return response.status;
  }));
  await world.clock.advanceBy(5000);
  assert.equal((await first).status, 503);
  assert.deepEqual(kinds(world), ["liveactivity", "alert"]);
  await world.clock.advanceBy(1000);
  assert.deepEqual(kinds(world), ["liveactivity", "alert", "liveactivity"]);
  assert.equal(world.pushes[2].deadlineMs, now + 35000);
  await world.clock.advanceBy(13999);
  assert.equal(answers, 0);
  await world.clock.advanceBy(1);
  assert.deepEqual(await Promise.all(later), [503, 503]);
});
