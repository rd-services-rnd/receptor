import { test } from "node:test";
import assert from "node:assert/strict";
import { SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { RelayRefusalKind } from "../../src/phone/phone-status.ts";
import {
  ALERT_PUSH_INTERVAL_MS, APNS_BACK_OFF_MS, clearSilentDebounce, decideWakePush, parseStoredPushWake, recordApnsThrottled, recordWakePushSent,
  SILENT_PUSH_WINDOW_MS, SILENT_PUSHES_PER_WINDOW, WAKE_DEBOUNCE_MS, WakePushDecision,
} from "../../src/phone/wake-limit.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { phoneSecret } from "../support/gateway-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const { Send, AlreadySent, Limited } = WakePushDecision;
const EMPTY = { lastBackgroundMs: null, lastAlertMs: null, silentWindowStartMs: null, silentWindowPushes: 0, blockedUntilMs: null };
const START = 1_700_000_000_000;

function sendSilentPushes(count: number) {
  let state = parseStoredPushWake(undefined);
  for (let i = 0; i < count; i++) state = recordWakePushSent(state, WakeKind.Background, START + i * WAKE_DEBOUNCE_MS);
  return state;
}

test("stored wake state is checked, and a row from before the limits still reads", () => {
  assert.deepEqual(parseStoredPushWake(null), EMPTY);
  assert.deepEqual(parseStoredPushWake({ lastBackgroundMs: -1, lastAlertMs: 1.5, silentWindowPushes: "9", blockedUntilMs: NaN }), EMPTY);
  assert.deepEqual(parseStoredPushWake({ lastBackgroundMs: 1_000, lastAlertMs: 0 }), { ...EMPTY, lastBackgroundMs: 1_000, lastAlertMs: 0 });
});

test("a second silent push waits 5 seconds, and a phone that connected may get one at once", () => {
  const state = sendSilentPushes(1);
  assert.equal(decideWakePush(state, WakeKind.Background, START + 4_999), AlreadySent);
  assert.equal(decideWakePush(state, WakeKind.Background, START + 5_000), Send);
  assert.equal(decideWakePush(clearSilentDebounce(state), WakeKind.Background, START + 1), Send);
});

test("silent pushes stop at 60 in an hour, whether or not the phone connects, and start again after it", () => {
  assert.equal(SILENT_PUSHES_PER_WINDOW, 60);
  const almost = sendSilentPushes(59);
  assert.equal(decideWakePush(almost, WakeKind.Background, START + 59 * WAKE_DEBOUNCE_MS), Send);
  const full = clearSilentDebounce(sendSilentPushes(60));
  assert.equal(decideWakePush(full, WakeKind.Background, START + 60 * WAKE_DEBOUNCE_MS), Limited);
  assert.equal(decideWakePush(full, WakeKind.Background, START + SILENT_PUSH_WINDOW_MS - 1), Limited);
  const nextHour = START + SILENT_PUSH_WINDOW_MS;
  assert.equal(decideWakePush(full, WakeKind.Background, nextHour), Send);
  assert.equal(recordWakePushSent(full, WakeKind.Background, nextHour).silentWindowPushes, 1);
});

test("an alert goes out at most once an hour, apart from the silent pushes", () => {
  const state = recordWakePushSent(sendSilentPushes(1), WakeKind.Alert, START);
  assert.equal(decideWakePush(state, WakeKind.Alert, START + ALERT_PUSH_INTERVAL_MS - 1), Limited);
  assert.equal(decideWakePush(state, WakeKind.Alert, START + ALERT_PUSH_INTERVAL_MS), Send);
  assert.equal(decideWakePush(state, WakeKind.Background, START + WAKE_DEBOUNCE_MS), Send);
});

test("a 429 from Apple stops both kinds for 15 minutes", () => {
  const state = recordApnsThrottled(parseStoredPushWake(undefined), START);
  for (const kind of [WakeKind.Background, WakeKind.Alert]) {
    assert.equal(decideWakePush(state, kind, START + APNS_BACK_OFF_MS - 1), Limited);
    assert.equal(decideWakePush(state, kind, START + APNS_BACK_OFF_MS), Send);
  }
});

async function assertRefusedAtOnce(world: Awaited<ReturnType<typeof setupWakeWorld>>) {
  const askedAtMs = world.clock.nowMs;
  const pending = world.mcpRequest();
  await world.clock.settle();
  const res = await pending;
  assert.equal(world.clock.nowMs, askedAtMs);
  assert.equal(res.status, 503);
  assert.equal(await res.text(), "The phone didn't wake in time. Open Receptor on the phone and try again.\n");
}

test("a looping agent gets the didn't wake answer at once after 60 silent pushes, though the phone woke and registered again each time", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  const token = world.phoneRows.rows.get(StorageKey.PushToken);
  for (let call = 0; call < SILENT_PUSHES_PER_WINDOW; call++) {
    const pending = world.mcpRequest();
    await world.clock.settle();
    const { serverSocket } = await world.connectPhone();
    await world.clock.settle();
    assert.equal((await pending).status, 200);
    assert.equal(await world.phoneObj.savePushToken(phoneSecret, token as never), true);
    world.sockets.splice(world.sockets.indexOf(serverSocket), 1);
    await world.clock.advanceBy(1_000);
  }
  assert.equal(world.pushes.length, SILENT_PUSHES_PER_WINDOW);
  await assertRefusedAtOnce(world);
  assert.equal(world.pushes.length, SILENT_PUSHES_PER_WINDOW);
  const status = await world.phoneObj.findPhoneStatus("user_owner1");
  assert.equal(status?.refusals[RelayRefusalKind.WakeTimeout]?.count, 1);

  await world.clock.advanceBy(SILENT_PUSH_WINDOW_MS);
  const later = world.mcpRequest();
  await world.clock.settle();
  await world.connectPhone();
  await world.clock.settle();
  assert.equal((await later).status, 200);
});

test("a phone that never wakes shows one alert an hour", async (t) => {
  const world = await setupWakeWorld();
  t.after(world.restore);
  for (let call = 0; call < 12; call++) {
    const pending = world.mcpRequest();
    await world.clock.advanceBy(WAKE_TIMEOUT_MS);
    assert.equal((await pending).status, 503);
    await world.clock.advanceBy(5 * 60_000 - WAKE_TIMEOUT_MS);
  }
  assert.equal(world.pushes.filter((push) => push.wakeKind === WakeKind.Background).length, 12);
  assert.equal(world.pushes.filter((push) => push.wakeKind === WakeKind.Alert).length, 1);
});

test("when Apple answers 429, waiting calls end at once and nothing is sent for 15 minutes", async (t) => {
  let isThrottled = true;
  const world = await setupWakeWorld({ apnsResult: () => isThrottled ? { kind: "throttled", reason: "TooManyRequests" } : { kind: "sent", uniqueId: null } });
  t.after(world.restore);
  await assertRefusedAtOnce(world);
  await world.clock.advanceBy(SILENT_GRACE_MS);
  await assertRefusedAtOnce(world);
  assert.equal(world.pushes.length, 1);

  isThrottled = false;
  await world.clock.advanceBy(APNS_BACK_OFF_MS);
  const later = world.mcpRequest();
  await world.clock.settle();
  await world.connectPhone();
  await world.clock.settle();
  assert.equal((await later).status, 200);
  assert.equal(world.pushes.length, 2);
});
