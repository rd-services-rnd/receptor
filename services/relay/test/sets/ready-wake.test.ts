import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { SET_SUPPORT, SET_VERSION } from "../../src/sets/set-phone.ts";
import type { ApnsSendResult } from "../../src/phone/apns.ts";
import { AWAITED_MS } from "../../src/phone/awaited-app.ts";
import { WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { ACTIVITY_STARTS_PER_HOUR, CARD_STARTS_PER_HOUR } from "../../src/phone/wake-limit.ts";
import { isJsonObject } from "../../src/shared/logic.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { namespace } from "../support/gateway-world.ts";
import { ids, setWorld } from "../support/set-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const startToken = { platform: "ios", activityToken: "ab".repeat(160), apnsEnv: "production", bundleId: "example.app" };
const ref = "agent" + ids[1];

interface Scene {
  isConnected?: boolean;
  hasIosToken?: boolean;
  awaited?: { ref?: string; name?: string; needsCard?: boolean };
  starts?: number;
  waitMs?: number;
  apnsResult?: ApnsSendResult;
}

async function collectSignIn(t: TestContext, { isConnected = false, hasIosToken = true, awaited, starts = 0, waitMs = 100, apnsResult }: Scene = {}) {
  const { env, approveAll, exchange } = await setWorld();
  const code = await approveAll([ids[1]]);
  const wake = await setupWakeWorld({
    phoneId: ids[1], sets: env, hasIosToken,
    ...(apnsResult && { apnsResult: ({ wakeKind }) => wakeKind === WakeKind.LiveActivity ? apnsResult : { kind: "sent", uniqueId: null } }),
  });
  t.after(wake.restore);
  wake.env.OWNER = env.OWNER;
  env.PHONE = namespace(() => wake.phoneObj) as typeof env.PHONE;
  if (awaited) wake.phoneRows.rows.set(StorageKey.ActivityToken, startToken);
  wake.phoneRows.rows.set(StorageKey.ActivityLimit, { starts: Array<number>(starts).fill(wake.clock.nowMs), blockedUntilMs: 0 });
  const connect = () => wake.connectPhone({ connections: [{ ref }] } as never, { [SET_SUPPORT]: SET_VERSION });
  const connected = isConnected || awaited ? await connect() : null;
  if (awaited) connected?.phoneClient.send(JSON.stringify({ t: "connection_awaited", ref, name: "Claude", needsCard: false, ...awaited }));
  await wake.clock.settle();
  if (connected && !isConnected) {
    connected.serverSocket.readyState = WebSocket.CLOSED;
    await wake.phoneObj.webSocketClose(connected.serverSocket as never);
  }
  await wake.clock.advanceBy(waitMs);
  connected?.received.splice(0);
  assert.equal((await exchange(code)).status, 200);
  await wake.clock.advanceBy(100);
  return { ...wake, connected, connect, kinds: () => wake.pushes.map(({ wakeKind }) => wakeKind) };
}

function listReady(received: unknown[] = []) {
  return received.filter((frame) => isJsonObject(frame) && frame.t === "connection_ready");
}

test("a sleeping iPhone that awaits an app is shown one card with the final words, and no other push", async t => {
  const { pushes, kinds, clock, mcpRequest } = await collectSignIn(t, { awaited: {} });
  const [{ sentAtMs, deadlineMs, readyApp, deviceToken }] = pushes;
  assert.deepEqual({ readyApp, deviceToken, lastsMs: deadlineMs! - sentAtMs }, { readyApp: "Claude", deviceToken: startToken.activityToken, lastsMs: AWAITED_MS });
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.deepEqual(kinds(), [WakeKind.LiveActivity]);
  const call = mcpRequest();
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  await call;
  assert.equal(pushes[1].wakeKind, WakeKind.LiveActivity);
  assert.equal(pushes[1].readyApp, undefined);
});

test("a connected iPhone hears that an app is ready and is shown a card only when it can't show a notification", async t => {
  for (const needsCard of [false, true]) {
    const { kinds, connected } = await collectSignIn(t, { isConnected: true, awaited: { needsCard } });
    assert.deepEqual(listReady(connected?.received), [{ t: "connection_ready", ref }]);
    assert.deepEqual(kinds(), needsCard ? [WakeKind.LiveActivity] : []);
  }
});

test("an older iPhone app is woken silently, hears that the app is ready and is never shown a card or an alert", async t => {
  const { kinds, connect, clock } = await collectSignIn(t);
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.deepEqual(kinds(), [WakeKind.Background]);
  const { received } = await connect();
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.deepEqual(listReady(received), [{ t: "connection_ready", ref }]);
});

test("an app the iPhone no longer awaits, or a different one, gets no card", async t => {
  for (const scene of [{ awaited: {}, waitMs: AWAITED_MS }, { awaited: { ref: "another" } }]) {
    assert.deepEqual((await collectSignIn(t, scene)).kinds(), [WakeKind.Background]);
  }
});

test("a card is never started from the starts kept for waiting calls", async t => {
  const { kinds, clock, mcpRequest } = await collectSignIn(t, { awaited: {}, starts: CARD_STARTS_PER_HOUR });
  assert.ok(CARD_STARTS_PER_HOUR < ACTIVITY_STARTS_PER_HOUR);
  assert.deepEqual(kinds(), [WakeKind.Background]);
  const call = mcpRequest();
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  await call;
  assert.equal(kinds()[1], WakeKind.LiveActivity);
});

test("a card Apple doesn't accept falls back to the silent push", async t => {
  for (const apnsResult of [{ kind: "invalid-token", status: 410, reason: "Unregistered" }, { kind: "failed", status: 500, reason: null }] as const) {
    assert.deepEqual((await collectSignIn(t, { awaited: {}, apnsResult })).kinds(), [WakeKind.LiveActivity, WakeKind.Background]);
  }
});

test("a phone without a push token is left asleep when an app collects its sign-in", async t => {
  assert.deepEqual((await collectSignIn(t, { hasIosToken: false })).kinds(), []);
});
