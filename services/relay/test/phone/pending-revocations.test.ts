import { PhoneResult } from "../../src/api/owner-api.ts";
import { NarrowKind } from "../../src/owner/narrow-command.ts";
import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { PendingRevocations } from "../../src/phone/pending-revocations.ts";
import { PhoneDO, fixture } from "../support/durable-objects.ts";
import { makeNarrowTestKeys } from "../support/narrow-keys.ts";
import { FakeClock } from "../support/wake-world.ts";

async function setUp(t: TestContext) {
  const env = { RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText };
  const clock = new FakeClock();
  t.mock.method(globalThis, "setTimeout", clock.setTimeout);
  t.mock.method(globalThis, "clearTimeout", clock.clearTimeout);
  const pending = new PendingRevocations(fixture({}).ctx.storage as never, env, async () => assert.fail());
  pending.queue("agent");
  const results: PhoneResult[] = [];
  const wait = () => pending.waitForResult("agent", false).then(result => { results.push(result); });
  return { pending, clock, results, wait };
}

for (const offline of [true, false]) {
  test(offline ? "a retry gets eight seconds after the phone went offline" : "overlapping waits each get eight seconds", async t => {
    const { pending, clock, results, wait } = await setUp(t);
    const socket = {} as WebSocket;
    if (offline) await pending.resume(socket);
    void wait();
    await clock.waitForTimer(8000);
    await clock.advanceBy(1000);
    if (offline) pending.stop(socket);
    void wait();
    await clock.waitForTimer(8000);
    await clock.advanceBy(7000);
    const first = offline ? PhoneResult.Offline : PhoneResult.NoAnswer;
    assert.deepEqual(results, [first]);
    await clock.advanceBy(999);
    assert.deepEqual(results, [first]);
    await clock.advanceBy(1);
    assert.deepEqual(results, [first, PhoneResult.NoAnswer]);
  });
}

test("confirmation clears every result timer", async t => {
  const { pending, clock, results, wait } = await setUp(t);
  const first = wait();
  await clock.waitForTimer(8000);
  await clock.advanceBy(1000);
  const second = wait();
  await clock.waitForTimer(8000);
  await pending.confirm("agent");
  await Promise.all([first, second]);
  assert.deepEqual(results, [PhoneResult.Done, PhoneResult.Done]);
  assert.equal(clock.pendingCount, 0);
});

test("confirmation while loading the signing key needs no wait", async t => {
  const { pending, clock, results, wait } = await setUp(t);
  void wait();
  await pending.confirm("agent");
  await clock.advanceBy(8000);
  assert.deepEqual(results, [PhoneResult.Done]);
});

test("the phone reports an offline ending directly and a completed one after reconnecting", async () => {
  const sockets: object[] = [];
  const phone = new PhoneDO(fixture({}, sockets).ctx as never, {} as never);
  assert.equal(await phone.waitForEnding("agent", NarrowKind.Revoke), PhoneResult.Offline);
  sockets.push({ readyState: WebSocket.OPEN });
  assert.equal(await phone.waitForEnding("agent", NarrowKind.Revoke), PhoneResult.Done);
});
