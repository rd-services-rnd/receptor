import { test } from "node:test";
import assert from "node:assert/strict";
import { WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { SET_SUPPORT, SET_VERSION } from "../../src/sets/set-phone.ts";
import { isJsonObject } from "../../src/shared/logic.ts";
import { checkoutPhone } from "../support/agent-sign-in.ts";
import { ids, OWNER } from "../support/set-world.ts";
import { sleepingMember } from "../support/sleeping-member.ts";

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
    assert.equal(result.reason, "wake_timeout");
    assert.equal(result.devices, undefined);
    assert.match(result.advice, /^Nothing ran\. Ask the owner to open Receptor on tablet, then ask tablet again\. Don't use another device instead/);
    const listed = (await (await exec("tablet", "receptor devices --json")).json()).result.structuredContent.devices;
    assert.equal(listed[1].status, "asleep");
    const [id] = stores.keys();
    const group = env.AGENT_SET.get(env.AGENT_SET.idFromName(id));
    assert.equal(checkoutPhone(group, OWNER, ids[1]).kind, expires === 10 ? "refresh" : "access");
    assert.deepEqual(frames, []);
  });
}

test("a second silent wake within the hour shows no alert and still says only to open Receptor", async t => {
  const { exec, clock, pushes } = await sleepingMember(t);
  const kinds: unknown[][] = [];
  for (let turn = 0; turn < 2; turn++) {
    const pending = exec("tablet");
    await clock.waitForTimer(WAKE_TIMEOUT_MS);
    await clock.advanceBy(WAKE_TIMEOUT_MS);
    const { reason, advice } = (await (await pending).json()).result.structuredContent;
    assert.equal(reason, "wake_timeout");
    assert.equal(advice, "Nothing ran. Ask the owner to open Receptor on tablet, then ask tablet again. Don't use another device instead unless the owner says so.");
    kinds.push(pushes.splice(0).map(p => p.wakeKind));
  }
  assert.deepEqual(kinds, [[WakeKind.Background, WakeKind.Alert], [WakeKind.Background]]);
});

test("an iPhone that takes the call and then goes may have run it, and it isn't sent again when the iPhone returns", async t => {
  const { exec, frames, clock, connectPhone, phoneObj } = await sleepingMember(t);
  const isRequest = (f: unknown) => isJsonObject(f) && f.t === "req";
  const first = await connectPhone({ ok: true }, { [SET_SUPPORT]: SET_VERSION });
  first.serverSocket.send = (data: string | ArrayBuffer) => { if (typeof data === "string") sent.push(JSON.parse(data)); };
  const sent: unknown[] = [];
  const pending = exec("tablet");
  for (let turn = 0; turn < 20 && !sent.some(isRequest); turn++) await clock.settle();
  assert.equal(sent.filter(isRequest).length, 1);
  await phoneObj.webSocketClose(first.serverSocket as never, 1001);
  const { reason, advice, devices } = (await (await pending).json()).result.structuredContent;
  assert.equal(reason, "outcome_unknown");
  assert.match(advice, /It may have run\. Check Activity on tablet before repeating it\.$/);
  assert.equal(devices, undefined);
  const next = await connectPhone({ ok: true }, { [SET_SUPPORT]: SET_VERSION });
  await clock.advanceBy(1000);
  assert.equal(next.received.some(isRequest), false);
  assert.deepEqual(frames, []);
});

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
