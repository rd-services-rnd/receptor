import { getEventListeners } from "node:events";
import { forwardToOwnedPhone, relayReplyWithRefusal, type GatewaySocket, type RelayedReply } from "../../src/gateway/gateway-forward.ts";
import { GatewayClose } from "../../src/gateway/gateway-frame.ts";
import { RelayEnd } from "../../src/phone/connection-records.ts";
import { FakeGatewaySocket } from "../support/fake-gateway-socket.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { buildAwakeFrame, isAwakeFrameFor, startWakeWait } from "../../src/gateway/gateway-wake.ts";

const REQUEST_ID = "0123456789abcdef0123456789abcdef";
const OTHER_ID = "fedcba9876543210fedcba9876543210";

test("buildAwakeFrame builds an awake frame for the request id", () => {
  assert.deepEqual(JSON.parse(buildAwakeFrame(REQUEST_ID)), { t: "awake", id: REQUEST_ID });
});

test("isAwakeFrameFor matches only a valid awake frame for the given id", () => {
  assert.equal(isAwakeFrameFor(buildAwakeFrame(REQUEST_ID), REQUEST_ID), true);
  assert.equal(isAwakeFrameFor(buildAwakeFrame(OTHER_ID), REQUEST_ID), false);
  assert.equal(isAwakeFrameFor(JSON.stringify({ t: "head", id: REQUEST_ID }), REQUEST_ID), false);
  assert.equal(isAwakeFrameFor(JSON.stringify(["awake", REQUEST_ID]), REQUEST_ID), false);
  assert.equal(isAwakeFrameFor(null, REQUEST_ID), false);
  assert.equal(isAwakeFrameFor(new ArrayBuffer(4), REQUEST_ID), false);
  const warnings: unknown[] = [];
  const originalWarn = console.warn;
  console.warn = (message: unknown) => { warnings.push(message); };
  try {
    assert.equal(isAwakeFrameFor("{invalid", REQUEST_ID), false);
    assert.deepEqual(warnings, ["Invalid gateway wake frame"]);
  } finally {
    console.warn = originalWarn;
  }
});

test("startWakeWait fires silent grace escalation at silentGraceMs and timeout at wakeTimeoutMs", (t) => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const events: string[] = [];
  startWakeWait({
    silentGraceMs: 4000,
    wakeTimeoutMs: 12_000,
    onEscalate: () => { events.push("escalate"); },
    onTimeout: () => { events.push("timeout"); },
  });

  t.mock.timers.tick(3999);
  assert.deepEqual(events, []);
  t.mock.timers.tick(1);
  assert.deepEqual(events, ["escalate"]);
  t.mock.timers.tick(7999);
  assert.deepEqual(events, ["escalate"]);
  t.mock.timers.tick(1);
  assert.deepEqual(events, ["escalate", "timeout"]);
});

test("cancel before silentGraceMs prevents both escalation and timeout", (t) => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const events: string[] = [];
  const wait = startWakeWait({
    silentGraceMs: 4000,
    wakeTimeoutMs: 12_000,
    onEscalate: () => { events.push("escalate"); },
    onTimeout: () => { events.push("timeout"); },
  });

  t.mock.timers.tick(2000);
  wait.cancel();
  wait.cancel();
  t.mock.timers.tick(20_000);
  assert.deepEqual(events, []);
});

test("cancel between silentGraceMs and wakeTimeoutMs prevents timeout", (t) => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const events: string[] = [];
  const wait = startWakeWait({
    silentGraceMs: 4000,
    wakeTimeoutMs: 12_000,
    onEscalate: () => { events.push("escalate"); },
    onTimeout: () => { events.push("timeout"); },
  });

  t.mock.timers.tick(5000);
  assert.deepEqual(events, ["escalate"]);
  wait.cancel();
  t.mock.timers.tick(20_000);
  assert.deepEqual(events, ["escalate"]);
});

test("does not schedule escalation when silentGraceMs is at least wakeTimeoutMs", (t) => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const events: string[] = [];
  startWakeWait({
    silentGraceMs: 12_000,
    wakeTimeoutMs: 12_000,
    onEscalate: () => { events.push("escalate"); },
    onTimeout: () => { events.push("timeout"); },
  });

  t.mock.timers.tick(12_000);
  assert.deepEqual(events, ["timeout"]);
});

test("a rejecting or throwing onEscalate logs one stable warning and still triggers timeout", async (t) => {
  const warnings: unknown[] = [];
  const originalWarn = console.warn;
  console.warn = (message: unknown) => { warnings.push(message); };
  try {
    t.mock.timers.enable({ apis: ["setTimeout"] });
    let timedOut = false;
    startWakeWait({
      silentGraceMs: 4000,
      wakeTimeoutMs: 12_000,
      onEscalate: () => Promise.reject(new Error("apns down")),
      onTimeout: () => { timedOut = true; },
    });
    t.mock.timers.tick(4000);
    await Promise.resolve();
    assert.deepEqual(warnings, ["Wake alert escalation failed"]);
    t.mock.timers.tick(8000);
    assert.equal(timedOut, true);

    warnings.length = 0;
    let syncTimedOut = false;
    startWakeWait({
      silentGraceMs: 4000,
      wakeTimeoutMs: 12_000,
      onEscalate: () => { throw new Error("sync failure"); },
      onTimeout: () => { syncTimedOut = true; },
    });
    t.mock.timers.tick(4000);
    assert.deepEqual(warnings, ["Wake alert escalation failed"]);
    t.mock.timers.tick(8000);
    assert.equal(syncTimedOut, true);
  } finally {
    console.warn = originalWarn;
  }
});

function buildCaller() {
  const caller = new AbortController();
  const ws = new FakeGatewaySocket();
  const reports: (boolean | null)[] = [];
  const onEnd = async (read: boolean | null) => { reports.push(read); };
  async function check(reply: RelayedReply, opened: boolean) {
    assert.deepEqual(ws.sent, []);
    assert.deepEqual(ws.closed, opened ? [[GatewayClose.Normal, RelayEnd.CallerLeft]] : []);
    assert.deepEqual(reports, [null]);
    assert.equal(reply.refusal, null);
    assert.equal(reply.res.status, 503);
    assert.match(await reply.res.text(), /^The phone is offline\./);
    assert.deepEqual(getEventListeners(caller.signal, "abort"), []);
  }
  return { caller, ws, onEnd, check };
}

for (const alreadyLeft of [true, false]) {
  test(alreadyLeft ? "a caller who already left starts no wake wait" : "leaving cancels wake even if the phone wakes afterwards", async (t) => {
    const { caller, ws, onEnd, check } = buildCaller();
    t.mock.timers.enable({ apis: ["setTimeout"] });
    const scheduled = t.mock.method(globalThis, "setTimeout");
    const cleared = t.mock.method(globalThis, "clearTimeout");
    const wake = { requestId: REQUEST_ID, silentGraceMs: 4000, wakeTimeoutMs: 12000, onEscalate: null };
    if (alreadyLeft) caller.abort();
    const reply = relayReplyWithRefusal(ws as GatewaySocket, ["request"], { replyTimeoutMs: 100, keepAliveMs: 10 }, wake, onEnd, undefined, caller.signal);
    assert.equal(scheduled.mock.callCount(), alreadyLeft ? 0 : 1);
    caller.abort();
    assert.deepEqual(cleared.mock.calls.map(call => call.arguments[0]), scheduled.mock.calls.map(call => call.result));
    ws.deliver(buildAwakeFrame(REQUEST_ID));
    await check(await reply, true);
  });
}

for (const stage of ["before opening", "during upgrade", "during refusal"]) {
  test(`a caller who left ${stage} sends no request to the phone`, async () => {
    const { caller, ws, onEnd, check } = buildCaller();
    let opens = 0;
    async function fetch() {
      opens++;
      caller.abort();
      return stage === "during upgrade" ? { status: 101, webSocket: ws } : new Response(null, { status: 403 });
    }
    const env = { PHONE: { idFromName: String, get: () => ({ fetch }) } };
    if (stage === "before opening") caller.abort();
    const reply = await forwardToOwnedPhone(env as never, "phone", "owner", "POST", new URL("https://phone/mcp"), {}, "", undefined, onEnd, 100, undefined, caller.signal);
    assert.equal(opens, stage === "before opening" ? 0 : 1);
    assert.equal(reply.kind, "reply");
    await check(reply, stage === "during upgrade");
  });
}
