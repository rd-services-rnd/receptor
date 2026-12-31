import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { SET_SUPPORT, SET_VERSION } from "../../src/sets/set-phone.ts";
import { WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { isJsonObject } from "../../src/shared/logic.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { namespace } from "../support/gateway-world.ts";
import { ids, setWorld } from "../support/set-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const startToken = { platform: "ios", activityToken: "ab".repeat(160), apnsEnv: "production", bundleId: "example.app" };
const ref = "agent" + ids[1];

async function collectSignIn(t: TestContext, { isConnected = false, hasIosToken = true } = {}) {
  const { env, approveAll, exchange } = await setWorld();
  const code = await approveAll([ids[1]]);
  const wake = await setupWakeWorld({ phoneId: ids[1], sets: env, hasIosToken });
  t.after(wake.restore);
  wake.env.OWNER = env.OWNER;
  env.PHONE = namespace(() => wake.phoneObj) as typeof env.PHONE;
  const connect = () => wake.connectPhone({ connections: [{ ref }] } as never, { [SET_SUPPORT]: SET_VERSION });
  const connected = isConnected ? await connect() : null;
  assert.equal((await exchange(code)).status, 200);
  await wake.clock.advanceBy(100);
  return { ...wake, connected, connect, kinds: () => wake.pushes.map(({ wakeKind }) => wakeKind) };
}

function listReady(received: unknown[] = []) {
  return received.filter((frame) => isJsonObject(frame) && frame.t === "connection_ready");
}

test("a sleeping iPhone gets one silent push and hears that the app is ready when it connects", async t => {
  const { kinds, connect, clock } = await collectSignIn(t);
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.deepEqual(kinds(), [WakeKind.Background]);
  const { received } = await connect();
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.deepEqual(listReady(received), [{ t: "connection_ready", ref }]);
});

test("a connected iPhone hears that the app is ready and gets no push", async t => {
  const { kinds, connected } = await collectSignIn(t, { isConnected: true });
  assert.deepEqual(listReady(connected?.received), [{ t: "connection_ready", ref }]);
  assert.deepEqual(kinds(), []);
});

test("a call right after the silent push still starts its own Live Activity", async t => {
  const { kinds, clock, mcpRequest, phoneRows } = await collectSignIn(t);
  phoneRows.rows.set(StorageKey.ActivityToken, startToken);
  const call = mcpRequest();
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  await call;
  assert.deepEqual(kinds().slice(0, 2), [WakeKind.Background, WakeKind.LiveActivity]);
  assert.deepEqual(phoneRows.rows.get(StorageKey.ActivityLimit).starts.length, 1);
});

test("a phone without a push token is left asleep when an app collects its sign-in", async t => {
  assert.deepEqual((await collectSignIn(t, { hasIosToken: false })).kinds(), []);
});

test("an iPhone hears that the app is ready after an earlier try the app never collected", async t => {
  const { env, approveAll, exchange } = await setWorld();
  const wake = await setupWakeWorld({ phoneId: ids[1], sets: env });
  t.after(wake.restore);
  wake.env.OWNER = env.OWNER;
  const asked = env.PHONE;
  const connected = namespace(() => wake.phoneObj) as typeof env.PHONE;
  const { received } = await wake.connectPhone({ connections: [{ ref }] } as never, { [SET_SUPPORT]: SET_VERSION });
  const collect = async (code: string) => {
    received.length = 0;
    env.PHONE = connected;
    assert.equal((await exchange(code)).status, 200);
    await wake.clock.advanceBy(100);
    env.PHONE = asked;
    return listReady(received);
  };
  assert.deepEqual(await collect(await approveAll([ids[1]])), [{ t: "connection_ready", ref }]);
  const uncollected = await approveAll([ids[1]]);
  assert.deepEqual(await collect(await approveAll([ids[1]])), [{ t: "connection_ready", ref }]);
  await approveAll([ids[1]]);
  assert.deepEqual(await collect(uncollected), []);
});
