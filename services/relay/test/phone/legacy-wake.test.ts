import assert from "node:assert/strict";
import { test } from "node:test";
import { createApnsSender } from "../../src/phone/apns.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { phoneId } from "../support/gateway-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

test("without an activity token the original wire requests and deadlines survive throttling and hourly limits", async t => {
  const requests: unknown[] = [];
  let throttle = false;
  const world = await setupWakeWorld({ apnsResult: request => sender.send(request) });
  t.after(world.restore);
  const { clock } = world;
  const sender = createApnsSender({ topic: "test.app" }, async () => ({ token: "test", issuedAtMs: clock.nowMs }), {
    nowMs: () => clock.nowMs,
    fetch: async (url, init) => {
      requests.push([clock.nowMs, String(url), init?.method, init?.headers, JSON.parse(String(init?.body))]);
      return throttle ? Response.json({ reason: "TooManyRequests" }, { status: 429 }) : new Response(null);
    },
  });

  function expected(at: number, wake: string, alert: boolean) {
    const wakeKind = alert ? "alert" : "background";
    return [at, "https://api.sandbox.push.apple.com/3/device/" + "ab".repeat(32), "POST", {
      authorization: "bearer test", "apns-topic": "test.app", "apns-push-type": wakeKind,
      "apns-priority": alert ? "10" : "5", "apns-expiration": String(Math.floor(at / 1000) + 30),
      "content-type": "application/json", ...(alert && { "apns-collapse-id": "wake-" + phoneId }),
    }, {
      aps: { "content-available": 1, ...(alert && {
        alert: { title: "Receptor", body: "An AI app is waiting to reach your iPhone. Open Receptor to connect." },
        sound: "default", "mutable-content": 1,
      }) },
      wake, wakeKind, sentAtMs: at,
    }];
  }

  async function attempt(silent: boolean, alert: boolean, immediate: boolean) {
    const at = clock.nowMs;
    const index = world.pushes.length;
    let answeredAt: number | undefined;
    const call = world.mcpRequest().then(reply => { answeredAt = clock.nowMs; return reply.status; });
    await clock.settle();
    if (!immediate) {
      await clock.advanceBy(19999);
      assert.equal(answeredAt, undefined);
      await clock.advanceBy(1);
    }
    assert.equal(await call, 503);
    assert.equal(answeredAt, at + (immediate ? 0 : 20000));
    const wake = world.pushes[index]?.wakeId;
    assert.deepEqual(requests.splice(0), silent ? [
      expected(at, wake, false), ...(alert ? [expected(at + 6000, wake, true)] : []),
    ] : []);
  }

  await attempt(true, true, false);
  await attempt(true, false, false);
  throttle = true;
  await attempt(true, false, true);
  throttle = false;
  await clock.advanceBy(899999);
  await attempt(false, false, true);
  await clock.advanceBy(1);
  await attempt(true, false, false);
  const state = world.phoneRows.rows.get(StorageKey.PushWake) as object;
  world.phoneRows.rows.set(StorageKey.PushWake, { ...state, silentWindowPushes: 60 });
  await attempt(false, false, true);
  await clock.advanceBy(3600000);
  await attempt(true, true, false);
});
