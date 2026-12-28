import { test } from "node:test";
import assert from "node:assert/strict";
import { forwardToOwnedPhone } from "../../src/gateway/gateway-forward.ts";
import { GatewayClose, GatewayPurpose, parseGatewayReply } from "../../src/gateway/gateway-frame.ts";
import { GATEWAY_AWAITING_WAKE_TAG, GATEWAY_WAKE_HEADER } from "../../src/gateway/gateway-wake.ts";
import { ApnsEnvironment, SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import type { ApnsSendResult } from "../../src/phone/apns.ts";
import { RelayRefusalKind } from "../../src/phone/phone-status.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { phoneId, phoneSecret } from "../support/gateway-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

test("sleeping iPhone wakes on silent push, connects before silentGraceMs, serves 200 with no alert push and zero alarms", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const pending = world.mcpRequest();
  await world.clock.advanceBy(1000);
  assert.equal(world.pushes.length, 1);
  assert.equal(world.pushes[0].wakeKind, WakeKind.Background);

  await world.connectPhone({ woke: "silent" });
  await world.clock.advanceBy(100);
  const res = await pending;
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { woke: "silent" });
  assert.equal(world.pushes.length, 1);
  assert.deepEqual(world.phoneRows.alarms, []);
});

test("silent push missed escalates to visible alert push at silentGraceMs, then serves 200 when phone connects", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const pending = world.mcpRequest();
  await world.clock.advanceBy(SILENT_GRACE_MS - 1);
  assert.deepEqual(world.pushes.map((p) => p.wakeKind), [WakeKind.Background]);

  await world.clock.advanceBy(1);
  assert.deepEqual(world.pushes.map((p) => p.wakeKind), [WakeKind.Background, WakeKind.Alert]);

  await world.connectPhone({ woke: "alert" });
  await world.clock.advanceBy(100);
  const res = await pending;
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { woke: "alert" });
  assert.deepEqual(world.phoneRows.alarms, []);
});

test("a file link wakes a sleeping iPhone silently and never raises an alert", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const pending = forwardToOwnedPhone(world.env as never, phoneId, "user_owner1", "GET", new URL("https://mcp.gateway.test/f/token"), {}, "", GatewayPurpose.FileLink);
  await world.clock.advanceBy(WAKE_TIMEOUT_MS);
  const reply = await pending;
  assert.equal(reply.kind === "reply" && reply.res.status, 503);
  assert.deepEqual(world.pushes.map((p) => p.wakeKind), [WakeKind.Background]);
});

test("phone never connects: silent push, alert push, 503 Retry-After 5 and WakeTimeout refusal recorded", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const pending = world.mcpRequest();
  await world.clock.advanceBy(WAKE_TIMEOUT_MS);
  const res = await pending;
  assert.equal(res.status, 503);
  assert.equal(res.headers.get("Retry-After"), "5");
  assert.equal(await res.text(), "The phone didn't wake in time. Open Receptor on the phone and try again.\n");
  assert.deepEqual(world.pushes.map((p) => p.wakeKind), [WakeKind.Background, WakeKind.Alert]);
  const status = await world.phoneObj.findPhoneStatus("user_owner1");
  assert.equal(status?.refusals[RelayRefusalKind.WakeTimeout]?.count, 1);
  assert.deepEqual(world.phoneRows.alarms, []);
});

test("concurrent burst while sleeping coalesces into one silent and one alert push and serves all waiting requests", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const p1 = world.mcpRequest('{"id":1}');
  const p2 = world.mcpRequest('{"id":2}');
  const p3 = world.mcpRequest('{"id":3}');
  await world.clock.advanceBy(SILENT_GRACE_MS);
  assert.deepEqual(world.pushes.map((p) => p.wakeKind), [WakeKind.Background, WakeKind.Alert]);

  await world.connectPhone({ burst: "ok" });
  await world.clock.advanceBy(100);
  const responses = await Promise.all([p1, p2, p3]);
  for (const res of responses) {
    assert.equal(res.status, 200);
    assert.deepEqual(await res.json(), { burst: "ok" });
  }
  assert.deepEqual(world.pushes.map((p) => p.wakeKind), [WakeKind.Background, WakeKind.Alert]);
});

test("invalid-token from APNs clears stored token, closes offline, and next request skips APNs", async (t) => {
  const world = await setupWakeWorld({
    apnsResult: () => ({ kind: "invalid-token", status: 410, reason: "Unregistered" }),
  });
  t.after(world.restore);
  const res1 = await world.mcpRequest();
  await world.clock.settle();
  assert.equal(res1.status, 503);
  assert.equal(world.pushes.length, 1);
  assert.equal(world.phoneRows.rows.has(StorageKey.PushToken), false);
  assert.equal(world.phoneRows.rows.has(StorageKey.PushWake), false);

  const res2 = await world.mcpRequest();
  await world.clock.settle();
  assert.equal(res2.status, 503);
  assert.equal(world.pushes.length, 1);
});

test("Android phone without push token gets immediate 503 offline with zero APNs calls", async (t) => {
  const world = await setupWakeWorld({ hasIosToken: false });
  t.after(world.restore);
  const res = await world.mcpRequest();
  await world.clock.settle();
  assert.equal(res.status, 503);
  assert.equal(world.pushes.length, 0);
});

test("already connected iPhone forwards immediately with zero APNs calls and no wake wait", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  await world.connectPhone({ live: true });
  const upgradeRes = await world.phoneObj.fetch(new Request(`https://phone/gateway?id=${"a".repeat(32)}`, { headers: { Upgrade: "websocket" } })) as unknown as { headers: Headers };
  assert.equal(upgradeRes.headers.get(GATEWAY_WAKE_HEADER), null);
  const res = await world.mcpRequest();
  await world.clock.settle();
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { live: true });
  assert.equal(world.pushes.length, 0);
});

test("stale phone disconnect does not kill awaiting-wake request", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const { serverSocket } = await world.connectPhone({ ok: true });
  await world.mcpRequest();
  world.sockets.splice(world.sockets.indexOf(serverSocket), 1);

  const waiting = world.mcpRequest();
  await world.clock.settle();
  await world.phoneObj.webSocketClose(serverSocket as never);
  const awaitingSocket = world.sockets.find((s) => s.tags?.includes(GATEWAY_AWAITING_WAKE_TAG))!;
  assert.deepEqual(awaitingSocket.closed, []);

  await world.connectPhone({ survived: true });
  await world.clock.advanceBy(100);
  const res = await waiting;
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { survived: true });
});

test("awaiting-wake socket rejects early request frames, skips cancel on early close, and closes on phone delete", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const reqId = "c".repeat(32);
  await world.phoneObj.fetch(new Request(`https://phone/gateway?id=${reqId}`, { headers: { Upgrade: "websocket" } }));
  const awaiting = world.sockets.find((s) => s.tags?.includes(GATEWAY_AWAITING_WAKE_TAG))!;
  await world.phoneObj.webSocketMessage(awaiting as never, JSON.stringify({ t: "req", id: reqId, method: "POST", path: "/mcp", headers: {}, body: "{}" }));
  assert.deepEqual(awaiting.closed, [[GatewayClose.WrongRequest, "wrong request"]]);

  const reqId2 = "d".repeat(32);
  await world.phoneObj.fetch(new Request(`https://phone/gateway?id=${reqId2}`, { headers: { Upgrade: "websocket" } }));
  const awaiting2 = world.sockets.find((s) => s.tags?.includes(`gateway-request:${reqId2}`))!;
  await world.phoneObj.webSocketClose(awaiting2 as never);

  const waiting = world.mcpRequest();
  await world.clock.settle();
  assert.equal(await world.phoneObj.deletePhone(phoneSecret), true);
  const deletedRes = await waiting;
  assert.equal(deletedRes.status, 503);
  assert.deepEqual(parseGatewayReply(JSON.stringify({ t: "awake", id: reqId })), { kind: "not-gateway" });
});

test("a phone that connects while the silent push is still in flight is served at once, without waiting for APNs", async (t) => {
  let settleApns!: (result: ApnsSendResult) => void;
  const world = await setupWakeWorld({ apnsResult: () => new Promise<ApnsSendResult>((resolve) => { settleApns = resolve; }) });
  t.after(world.restore);
  const pending = world.mcpRequest();
  await world.clock.settle();
  assert.equal(world.pushes.length, 1);
  assert.ok(world.sockets.some((s) => s.tags?.includes(GATEWAY_AWAITING_WAKE_TAG)));

  await world.connectPhone({ midCall: true });
  await world.clock.advanceBy(100);
  const res = await pending;
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { midCall: true });

  settleApns({ kind: "sent", uniqueId: null });
  await world.clock.settle();
  assert.equal(world.pushes.length, 1);
});

test("an invalid-token answer for a push token the phone has since replaced keeps the new token and the waiting request", async (t) => {
  let settleApns!: (result: ApnsSendResult) => void;
  const world = await setupWakeWorld({ apnsResult: () => new Promise<ApnsSendResult>((resolve) => { settleApns = resolve; }) });
  t.after(world.restore);
  const pending = world.mcpRequest();
  await world.clock.settle();
  const rotated = { platform: "ios" as const, apnsToken: "cd".repeat(32), apnsEnv: ApnsEnvironment.Sandbox, bundleId: "app.receptor.ios" };
  assert.equal(await world.phoneObj.savePushToken(phoneSecret, rotated), true);
  settleApns({ kind: "invalid-token", status: 410, reason: "Unregistered" });
  await world.clock.settle();

  assert.deepEqual(world.phoneRows.rows.get(StorageKey.PushToken), rotated);
  const awaiting = world.sockets.find((s) => s.tags?.includes(GATEWAY_AWAITING_WAKE_TAG))!;
  assert.deepEqual(awaiting.closed, []);

  await world.connectPhone({ rotated: true });
  await world.clock.advanceBy(100);
  const res = await pending;
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { rotated: true });
});

test("both wake attempts carry the phone registration environment", async t => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const key = StorageKey.PushToken;
  const registration = world.phoneRows.rows.get(key) as object;
  world.phoneRows.rows.set(key, { ...registration, apnsEnv: ApnsEnvironment.Production });
  const pending = world.mcpRequest();
  await world.clock.advanceBy(WAKE_TIMEOUT_MS);
  await pending;
  assert.deepEqual(world.pushes.map(push => push.apnsEnv), [ApnsEnvironment.Production, ApnsEnvironment.Production]);
});
