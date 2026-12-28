import assert from "node:assert/strict";
import { test } from "node:test";
import { forwardToOwnedPhone } from "../../src/gateway/gateway-forward.ts";
import { GatewayPurpose } from "../../src/gateway/gateway-frame.ts";
import type { ApnsPushRequest, ApnsSendResult } from "../../src/phone/apns.ts";
import { CallEnd, type CallRecord } from "../../src/phone/connection-records.ts";
import { SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { SILENT_PUSHES_PER_WINDOW } from "../../src/phone/wake-limit.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { phoneId } from "../support/gateway-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const OWNER = "user_owner1";
const UNIQUE_ID = "0a1b2c3d-0000-4000-8000-000000000001";

type World = Awaited<ReturnType<typeof setupWakeWorld>>;

async function inWorld(run: (world: World) => Promise<void>, apnsResult?: (request: ApnsPushRequest) => ApnsSendResult | Promise<ApnsSendResult>): Promise<void> {
  const world = await setupWakeWorld({ apnsResult });
  try { await run(world); } finally { world.restore(); }
}

async function send(world: World, signal?: AbortSignal): Promise<void> {
  const reply = await forwardToOwnedPhone(world.env as never, phoneId, OWNER, "POST", new URL("https://mcp.gateway.test/mcp?secret=1"), { authorization: "Bearer secret" }, '{"cmd":"receptor status"}', GatewayPurpose.DeviceSet, undefined, undefined, undefined, signal);
  if (reply.kind === "reply") await reply.res.text();
}

async function listCalls(world: World): Promise<CallRecord[]> {
  return (await world.phoneObj.listConnectionRecords(OWNER)).filter((record) => record.kind === "call");
}

test("a call the phone slept through keeps when each push was sent and what Apple answered", () => inWorld(async (world) => {
  const startedAtMs = world.clock.nowMs;
  const pending = send(world);
  await world.clock.advanceBy(WAKE_TIMEOUT_MS);
  await pending;
  const [call] = await listCalls(world);
  assert.equal(call.end, CallEnd.WakeTimeout);
  assert.deepEqual(call.wakePushes, {
    background: { outcome: "sent", atMs: startedAtMs, apnsStatus: 200, apnsReason: null, apnsUniqueId: UNIQUE_ID },
    alert: { outcome: "sent", atMs: startedAtMs + SILENT_GRACE_MS, apnsStatus: 500, apnsReason: "InternalServerError", apnsUniqueId: null },
  });
  assert.deepEqual(world.pushes.map((push) => push.sentAtMs), [startedAtMs, startedAtMs + SILENT_GRACE_MS]);
  assert.doesNotMatch(JSON.stringify(world.phoneRows.rows.get(StorageKey.ConnectionRecords)), /secret|mcp|receptor status|abab/);
}, ({ wakeKind }) => wakeKind === WakeKind.Background ? { kind: "sent", uniqueId: UNIQUE_ID } : { kind: "failed", status: 500, reason: "InternalServerError" }));

test("a second call within the debounce is kept as already sent, and its alert as limited", () => inWorld(async (world) => {
  const first = send(world);
  await world.clock.advanceBy(1_000);
  const second = send(world);
  const secondAtMs = world.clock.nowMs;
  await world.clock.advanceBy(WAKE_TIMEOUT_MS);
  await Promise.all([first, second]);
  const [latest] = await listCalls(world);
  assert.deepEqual(latest.wakePushes, {
    background: { outcome: "already_sent", atMs: secondAtMs, apnsStatus: null, apnsReason: null, apnsUniqueId: null },
    alert: { outcome: "limited", atMs: secondAtMs + SILENT_GRACE_MS, apnsStatus: null, apnsReason: null, apnsUniqueId: null },
  });
  assert.deepEqual(world.pushes.map((push) => push.wakeKind), [WakeKind.Background, WakeKind.Alert]);
}));

test("a silent push our own limit refuses is kept as limited, with no alert", () => inWorld(async (world) => {
  const nowMs = world.clock.nowMs;
  world.phoneRows.rows.set(StorageKey.PushWake, { silentWindowStartMs: nowMs, silentWindowPushes: SILENT_PUSHES_PER_WINDOW });
  const pending = send(world);
  await world.clock.settle();
  await pending;
  assert.deepEqual((await listCalls(world))[0].wakePushes, {
    background: { outcome: "limited", atMs: nowMs, apnsStatus: null, apnsReason: null, apnsUniqueId: null },
    alert: null,
  });
  assert.deepEqual(world.pushes, []);
}));

for (const [name, result, expected] of [
  ["throttles", { kind: "throttled", reason: "TooManyRequests" }, { outcome: "sent", apnsStatus: 429, apnsReason: "TooManyRequests" }],
  ["refuses the token of", { kind: "invalid-token", status: 410, reason: "Unregistered" }, { outcome: "sent", apnsStatus: 410, apnsReason: "Unregistered" }],
] as const satisfies readonly (readonly [string, ApnsSendResult, object])[]) {
  test(`a push Apple ${name} keeps Apple's answer before the call is closed`, () => inWorld(async (world) => {
    const atMs = world.clock.nowMs;
    const pending = send(world);
    await world.clock.settle();
    await pending;
    assert.deepEqual((await listCalls(world))[0].wakePushes, { background: { ...expected, atMs, apnsUniqueId: null }, alert: null });
  }, () => result));
}

test("a push Apple never answered is told apart from one still waiting for its answer", () => inWorld(async (world) => {
  const pending = send(world);
  await world.clock.advanceBy(WAKE_TIMEOUT_MS);
  await pending;
  const { wakePushes } = (await listCalls(world))[0];
  assert.deepEqual([wakePushes?.background?.outcome, wakePushes?.background?.apnsStatus], ["no_answer", null]);
  assert.deepEqual([wakePushes?.alert?.outcome, wakePushes?.alert?.apnsStatus], ["sent", null]);
}, ({ wakeKind }) => wakeKind === WakeKind.Background ? { kind: "failed", status: null, reason: null } : new Promise(() => {})));

test("a call for a phone that is already connected keeps no pushes", () => inWorld(async (world) => {
  const phone = await world.connectPhone();
  phone.serverSocket.send = () => {};
  const caller = new AbortController();
  const pending = send(world, caller.signal);
  await world.clock.settle();
  caller.abort();
  await pending;
  await world.clock.settle();
  const [call] = await listCalls(world);
  assert.equal(call.isWoken, false);
  assert.equal("wakePushes" in call, false);
}));
