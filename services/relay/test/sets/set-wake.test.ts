import { test, type TestContext } from "node:test";
import assert from "node:assert/strict";
import { WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { SET_SUPPORT, SET_VERSION } from "../../src/sets/set-phone.ts";
import { isJsonObject } from "../../src/shared/logic.ts";
import { namespace } from "../support/gateway-world.ts";
import { checkoutPhone } from "../support/agent-sign-in.ts";
import { ids, OWNER, setWorld, signedIn } from "../support/set-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

async function sleepingMember(t: TestContext, expires = 900, hasIosToken = true) {
  const world = await signedIn(2, expires);
  const { env } = world;
  const phones = env.PHONE;
  const wake = await setupWakeWorld({ phoneId: ids[1], sets: env, hasIosToken });
  t.after(wake.restore);
  env.PHONE = namespace(id => id === ids[1] ? wake.phoneObj : phones.get(phones.idFromName(id))) as typeof phones;
  return { ...world, ...wake };
}

test("only the selected sleeping member wakes and serves the set request on a capable socket", async t => {
  const { exec, frames, clock, pushes, connectPhone, phoneObj } = await sleepingMember(t);
  assert.equal(await phoneObj.supportsDeviceSets("user_owner1"), false);
  assert.equal((await (await exec(undefined)).json()).result.isError, true);
  assert.equal(pushes.length, 0);
  const pending = exec("tablet");
  await clock.waitForTimer(WAKE_TIMEOUT_MS);
  await clock.advanceBy(1000);
  assert.deepEqual(pushes.map(p => [p.phoneId, p.wakeKind]), [[ids[1], WakeKind.Background]]);
  const { received } = await connectPhone({ ok: true }, { [SET_SUPPORT]: SET_VERSION });
  await clock.advanceBy(100);
  assert.deepEqual(await (await pending).json(), { ok: true });
  assert.equal(received.filter(f => isJsonObject(f) && f.t === "req").length, 1);
  assert.deepEqual(frames, []);
});

for (const expires of [900, 10]) {
  test("wake timeout keeps the member signed in without fallback, token lifetime " + expires, async t => {
    const { exec, frames, clock, pushes, stores, env } = await sleepingMember(t, expires);
    const pending = exec("tablet");
    await clock.waitForTimer(WAKE_TIMEOUT_MS);
    await clock.advanceBy(WAKE_TIMEOUT_MS - 1);
    assert.deepEqual(pushes.map(p => p.wakeKind), [WakeKind.Background, WakeKind.Alert]);
    await clock.advanceBy(1);
    const result = (await (await pending).json()).result.structuredContent;
    assert.equal(result.reason, "device-offline");
    assert.equal(result.devices[1].status, "offline");
    const [id] = stores.keys();
    const group = env.AGENT_SET.get(env.AGENT_SET.idFromName(id));
    assert.equal(checkoutPhone(group, OWNER, ids[1]).kind, expires === 10 ? "refresh" : "access");
    assert.deepEqual(frames, []);
  });
}

test("a phone without set support on reconnect receives no set request", async t => {
  const { exec, frames, clock, pushes, connectPhone } = await sleepingMember(t);
  const pending = exec("tablet");
  await clock.waitForTimer(WAKE_TIMEOUT_MS);
  await clock.advanceBy(1000);
  assert.equal(pushes.length, 1);
  const { received } = await connectPhone();
  await clock.advanceBy(100);
  assert.equal((await (await pending).json()).result.structuredContent.reason, "device-offline");
  assert.equal(received.some(f => isJsonObject(f) && f.t === "req"), false);
  assert.deepEqual(frames, []);
});

test("a different owner cannot be woken by the old set", async t => {
  const { exec, frames, pushes, phoneObj } = await sleepingMember(t);
  await phoneObj.linkOwner("user_other");
  assert.equal((await (await exec("tablet")).json()).result.structuredContent.reason, "device-offline");
  assert.deepEqual(pushes, []);
  assert.deepEqual(frames, []);
});

test("a change of owner while waking cancels delivery", async t => {
  const { exec, frames, clock, pushes, connectPhone, phoneObj } = await sleepingMember(t);
  const pending = exec("tablet");
  await clock.waitForTimer(WAKE_TIMEOUT_MS);
  await clock.advanceBy(1000);
  assert.equal(pushes.length, 1);
  await phoneObj.linkOwner("user_other");
  const { received } = await connectPhone({ ok: true }, { [SET_SUPPORT]: SET_VERSION });
  await clock.advanceBy(100);
  assert.equal((await (await pending).json()).result.structuredContent.reason, "device-offline");
  assert.equal(received.some(f => isJsonObject(f) && f.t === "req"), false);
  assert.deepEqual(frames, []);
});

test("a sleeping member without a token stays offline", async t => {
  const { exec, frames, pushes } = await sleepingMember(t, 900, false);
  assert.equal((await (await exec("tablet")).json()).result.structuredContent.reason, "device-offline");
  assert.deepEqual(pushes, []);
  assert.deepEqual(frames, []);
});

async function collectSignIn(t: TestContext, { isConnected = false, hasIosToken = true } = {}) {
  const { env, approveAll, exchange } = await setWorld();
  const code = await approveAll([ids[1]]);
  const wake = await setupWakeWorld({ phoneId: ids[1], sets: env, hasIosToken });
  t.after(wake.restore);
  wake.env.OWNER = env.OWNER;
  env.PHONE = namespace(() => wake.phoneObj) as typeof env.PHONE;
  const ref = "agent" + ids[1];
  const connect = () => wake.connectPhone({ connections: [{ ref }] } as never, { [SET_SUPPORT]: SET_VERSION });
  const connected = isConnected ? await connect() : null;
  await wake.clock.advanceBy(100);
  connected?.received.splice(0);
  assert.equal((await exchange(code)).status, 200);
  await wake.clock.advanceBy(100);
  return { ...wake, ready: { t: "connection_ready", ref }, connected, connect };
}

test("a sleeping iPhone is woken silently when an agent collects its sign-in, and then hears that it is ready", async t => {
  const { pushes, connect, clock, ready } = await collectSignIn(t);
  assert.deepEqual(pushes.map(p => [p.phoneId, p.wakeKind]), [[ids[1], WakeKind.Background]]);
  const { received } = await connect();
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.deepEqual(received.filter(f => isJsonObject(f) && f.t === "connection_ready"), [ready]);
  assert.equal(pushes.length, 1);
});

test("an iPhone that never answers that wake is shown no alert", async t => {
  const { pushes, clock } = await collectSignIn(t);
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.deepEqual(pushes.map(p => p.wakeKind), [WakeKind.Background]);
});

test("a connected iPhone hears that an agent is ready without a push", async t => {
  const { pushes, connected, ready } = await collectSignIn(t, { isConnected: true });
  assert.deepEqual(connected?.received.filter(f => isJsonObject(f) && f.t === "connection_ready"), [ready]);
  assert.deepEqual(pushes, []);
});

test("a phone without a push token is left asleep when an agent collects its sign-in", async t => {
  const { pushes } = await collectSignIn(t, { hasIosToken: false });
  assert.deepEqual(pushes, []);
});
