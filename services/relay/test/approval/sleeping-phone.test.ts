import { canApprove } from "../../src/approval/choosable-phones.ts";
import { PhoneDO } from "../support/durable-objects.ts";
import { isJsonObject } from "../../src/shared/logic.ts";
import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { APPROVAL_HEADER } from "../../src/approval/approval-reason.ts";
import { checkWithPhone } from "../../src/approval/phone-approval.ts";
import { SET_SUPPORT, SET_VERSION } from "../../src/sets/set-phone.ts";
import { SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { namespace } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { ids, OWNER, setWorld } from "../support/set-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const capable = { [SET_SUPPORT]: SET_VERSION, [APPROVAL_HEADER]: SET_VERSION };
const id = ids[0];

async function setup(t: TestContext, hasIosToken = true, phones = [id]) {
  const world = await setWorld(phones);
  const wake = await setupWakeWorld({ phoneId: id, sets: world.env, hasIosToken });
  t.after(wake.restore);
  const others = world.env.PHONE;
  world.env.PHONE = namespace(key => key === id ? wake.phoneObj : others.get(others.idFromName(key))) as typeof world.env.PHONE;
  async function sleep(socket: Awaited<ReturnType<typeof wake.connectPhone>>["serverSocket"]) {
    Object.assign(socket, { readyState: WebSocket.CLOSED });
    await wake.phoneObj.webSocketClose(socket as never, 1000, "idle");
  }
  const page = async () => (await world.get(world.start)).text();
  return { ...wake, ...world, sleep, page };
}

test("the only sleeping iPhone is offered and selected without sending a push", async t => {
  const { connectPhone, sleep, page, pushes, phoneObj } = await setup(t);
  assert.match(await page(), /More phones[\s\S]* disabled/);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  const html = await page();
  assert.doesNotMatch(html, /More phones/);
  assert.match(html, new RegExp('value="' + id + '" checked'));
  assert.match(html, /Last seen/);
  await phoneObj.savePickerChoice(OWNER, "Tablet", true);
  assert.match(await page(), /More phones[\s\S]*Tablet/);
  assert.deepEqual(pushes, []);
});

for (const platform of ["ios", "android"]) {
  test("the only unavailable phone is visible without expanding More phones on " + platform, async t => {
    const { connectPhone, sleep, page, pushes } = await setup(t, platform === "android");
    await sleep((await connectPhone(undefined, { ...capable, "Receptor-Platform": platform })).serverSocket);
    assert.match(await page(), /<details open><summary[^>]*>More phones[\s\S]* disabled/);
    assert.deepEqual(pushes, []);
  });
}

test("an online Android phone and a sleeping iPhone both need an explicit choice", async t => {
  const { connectPhone, sleep, page, pushes } = await setup(t, true, [id, "000000000004"]);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  const html = await page();
  assert.match(html, /Studio/);
  assert.equal(html.match(/type="checkbox"/g)?.length, 2);
  assert.doesNotMatch(html, /More phones| checked| disabled/);
  assert.deepEqual(pushes, []);
});

test("the last connection must have supported both sets and named approval", async t => {
  const { connectPhone, sleep, page } = await setup(t);
  for (const headers of [capable, { [SET_SUPPORT]: SET_VERSION }, { [APPROVAL_HEADER]: SET_VERSION }]) {
    await sleep((await connectPhone(undefined, headers)).serverSocket);
    assert.equal((await page()).includes(" disabled"), headers !== capable);
  }
});

test("only Continue wakes the phone and a late receipt survives the wake and polling", async t => {
  const { connectPhone, sleep, page, begin, clock, pushes, check, phoneRows, env } = await setup(t);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  await page();
  await page();
  assert.deepEqual(pushes, []);
  const pending = begin([id]);
  await clock.waitForTimer(WAKE_TIMEOUT_MS);
  await clock.advanceBy(SILENT_GRACE_MS - 1);
  assert.deepEqual(pushes.map(p => p.wakeKind), [WakeKind.Background]);
  await clock.advanceBy(1);
  assert.deepEqual(pushes.map(p => p.wakeKind), [WakeKind.Background, WakeKind.Alert]);
  await clock.advanceBy(WAKE_TIMEOUT_MS - SILENT_GRACE_MS - 1);
  const reply = { ok: true, status: "waiting", id: "pending", matchNumber: "42" };
  const { serverSocket } = await connectPhone(reply, capable);
  const step = await pending;
  assert.equal((await check(step)).kind, "waiting");
  await sleep(serverSocket);
  const limits = structuredClone(phoneRows.rows.get(StorageKey.PushWake));
  for (let i = 0; i < 8; i++) {
    await clock.advanceBy(1000);
    const result = await check(step);
    assert.ok(result.kind === "waiting" && result.notice?.startsWith("Open Receptor on "));
  }
  const race = checkWithPhone({ env, account: OWNER, origin: GATEWAY_ORIGIN }, id, "pending");
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.equal((await race).kind, "unreachable");
  assert.deepEqual(phoneRows.rows.get(StorageKey.PushWake), limits);
  assert.equal(pushes.length, 2);
  await connectPhone(reply, capable);
  const resumed = await check(step);
  assert.ok(resumed.kind === "waiting" && resumed.matchNumber === "42" && resumed.notice === null);
});

test("a phone that never wakes gets the existing no receipt page", async t => {
  const { connectPhone, sleep, begin, get, clock, pushes } = await setup(t);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  const pending = begin([id]);
  await clock.waitForTimer(WAKE_TIMEOUT_MS);
  await clock.advanceBy(WAKE_TIMEOUT_MS);
  assert.match(await (await get(await pending)).text(), /Open Receptor on /);
  assert.deepEqual(pushes.map(p => p.wakeKind), [WakeKind.Background, WakeKind.Alert]);
});

test("without an APNs sender the remembered iPhone cannot start approval", async t => {
  const { connectPhone, sleep, page, phoneRows, env, get, start, pushes } = await setup(t);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  const phone = new PhoneDO(phoneRows.ctx, env);
  env.PHONE = namespace(() => phone) as typeof env.PHONE;
  assert.match(await page(), /<details open>[\s\S]* disabled/);
  assert.equal((await get(start, new URLSearchParams({ phone: id }))).status, 400);
  assert.deepEqual(pushes, []);
});

test("a replacement socket must still support named approval before the request is sent", async t => {
  const { connectPhone, sleep, begin, clock, get } = await setup(t);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  const pending = begin([id]);
  await clock.waitForTimer(WAKE_TIMEOUT_MS);
  const { received } = await connectPhone(undefined, { [SET_SUPPORT]: SET_VERSION });
  assert.match(await (await get(await pending)).text(), /Open Receptor on /);
  assert.equal(received.some(frame => isJsonObject(frame) && frame.t === "req"), false);
});

test("a phone removed while asleep cannot be chosen by its previous owner", async t => {
  const { connectPhone, sleep, get, start, phoneObj, pushes } = await setup(t);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  await phoneObj.releaseOwner(OWNER);
  assert.equal((await get(start, new URLSearchParams({ phone: id }))).status, 409);
  assert.deepEqual(pushes, []);
});

test("a connected Android phone stays selected above an unavailable Android phone", async () => {
  const { get, start, state } = await setWorld([id, "000000000004"]);
  state.offline.add("000000000004");
  const html = await (await get(start)).text();
  assert.match(html, / checked[\s\S]*Work phone[\s\S]*<details><summary[^>]*>More phones[\s\S]* disabled[\s\S]*Studio/);
});

test("a stored iPhone seen before capabilities were recorded stays unavailable until it reconnects", async t => {
  const { phoneRows, page, pushes, connectPhone, sleep } = await setup(t);
  phoneRows.rows.set(StorageKey.Seen, { platform: "ios", lastSeenMs: Date.now(), appVersion: null, deviceName: null });
  assert.match(await page(), /<details open>[\s\S]* disabled[\s\S]*Last seen/);
  await sleep((await connectPhone(undefined, capable)).serverSocket);
  assert.match(await page(), new RegExp('value="' + id + '" checked'));
  assert.deepEqual(pushes, []);
});

test("the final approval check requires a live socket even for a wakeable phone", async t => {
  const { env, connectPhone, sleep, pushes } = await setup(t);
  const { serverSocket } = await connectPhone(undefined, capable);
  assert.equal(await canApprove(env, OWNER, id), true);
  await sleep(serverSocket);
  assert.equal(await canApprove(env, OWNER, id), false);
  assert.deepEqual(pushes, []);
});
