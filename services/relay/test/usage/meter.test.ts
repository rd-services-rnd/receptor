import { sha256Hex } from "../../src/shared/logic.ts";
import { test } from "node:test";
import { enablePhoneUpgrades, PhoneSocket } from "../support/phone-upgrades.ts";
import assert from "node:assert/strict";
import { fixture, OwnerDO, PhoneDO } from "../support/durable-objects.ts";
import { addUsage, planUsageExpiry, parseUsage, toDayKey, toFileLinkDayKey, toMonthKey, toUtcDate, USAGE_RETENTION_DAYS } from "../../src/usage/meter.ts";
import { GATEWAY_REQUEST_TAG } from "../../src/gateway/gateway-frame.ts";

const DAY_MS = 86_400_000;
const at = Date.UTC(2026, 10, 16, 12);

test("usage is kept per UTC day and per UTC month", () => {
  assert.equal(toDayKey(at), "usage-day:2026-11-16");
  assert.equal(toMonthKey(at), "usage-month:2026-11");
  assert.equal(toDayKey(Date.UTC(2026, 10, 16, 23, 59, 59)), "usage-day:2026-11-16");
});

test("counts add up, and an unreadable stored record counts as empty", () => {
  assert.deepEqual(addUsage({ requests: 2, bytes: 10, durationMs: 5 }, { requests: 1, bytes: 3, durationMs: 4 }), { requests: 3, bytes: 13, durationMs: 9 });
  assert.deepEqual(parseUsage("junk"), { requests: 0, bytes: 0, durationMs: 0 });
  assert.deepEqual(parseUsage({ requests: -1, bytes: "x", durationMs: 7 }), { requests: 0, bytes: 0, durationMs: 7 });
});

test("days and months older than the retention period are listed for deletion", () => {
  const keys = [
    toDayKey(at), toDayKey(at - (USAGE_RETENTION_DAYS - 1) * DAY_MS), toDayKey(at - (USAGE_RETENTION_DAYS + 1) * DAY_MS),
    toMonthKey(at), "usage-month:2026-08", "usage-month:2026-07", "usage-month:2026-06", "usage-day:garbage",
  ];
  assert.deepEqual(planUsageExpiry(keys, at).expired.sort(), [toDayKey(at - (USAGE_RETENTION_DAYS + 1) * DAY_MS), "usage-day:garbage", "usage-month:2026-06", "usage-month:2026-07"].sort());
});

test("file-link counts are kept per UTC day and expire with the other usage records", () => {
  assert.equal(toFileLinkDayKey(at), "usage-file-link-day:2026-11-16");
  const old = toFileLinkDayKey(at - (USAGE_RETENTION_DAYS + 1) * DAY_MS);
  const keys = [toFileLinkDayKey(at), toFileLinkDayKey(at - (USAGE_RETENTION_DAYS - 1) * DAY_MS), old, "usage-file-link-day:garbage"];
  assert.deepEqual(planUsageExpiry(keys, at).expired.sort(), [old, "usage-file-link-day:garbage"].sort());
});

enablePhoneUpgrades();

const id = "0123456789abcdef0123456789abcdef";
const req = JSON.stringify({ t: "req", id, method: "POST", path: "/mcp", headers: {}, body: "{\"secret\":\"never stored\"}" });
const head = JSON.stringify({ t: "head", id, status: 200, headers: { "content-type": "application/json" } });
const chunk = JSON.stringify({ t: "chunk", id, data: "{\"result\":\"also never stored\"}" });
const end = JSON.stringify({ t: "end", id });
const utf8 = (text: string) => new TextEncoder().encode(text).byteLength;

interface World {
  ownerRows: ReturnType<typeof fixture>;
  owner: InstanceType<typeof OwnerDO>;
  env: Record<string, unknown>;
}

function buildAccount(): World {
  const ownerRows = fixture({});
  const env: Record<string, unknown> = {};
  const owner = new OwnerDO(ownerRows.ctx, env);
  env.OWNER = { idFromName: (name: string) => name, get: (name: string) => (name === "user_owner1" ? owner : assert.fail(`billed ${name}`)) };
  return { ownerRows, owner, env };
}

async function runOneRequest(finish: "end" | "agent-gone" | "never-sent", world = buildAccount(), phoneId = "0123456789ab") {
  const phone = new PhoneSocket();
  const f = fixture({ id: phoneId, owner: "user_owner1", auth: { secretHash: "x", host: "h", created: 1 } }, finish === "never-sent" ? [] : [phone]);
  const object = new PhoneDO(f.ctx, world.env as never);
  world.owner.admitToolCall(Date.now());
  await object.fetch(new Request(`https://phone/gateway?id=${id}`, { headers: { Upgrade: "websocket" } }));
  const [request] = f.ctx.getWebSockets(GATEWAY_REQUEST_TAG) as unknown as WebSocket[];
  await object.webSocketMessage(request, req);
  if (finish !== "never-sent") {
    await object.webSocketMessage(phone as unknown as WebSocket, head);
    await object.webSocketMessage(phone as unknown as WebSocket, chunk);
    if (finish === "end") await object.webSocketMessage(phone as unknown as WebSocket, end);
  }
  await object.webSocketClose(request);
  await object.webSocketClose(request);
  return { phoneRows: f, ...world };
}

test("a finished call is counted once, against the phone's owner, with the bytes that crossed and its duration", async () => {
  const { ownerRows, owner, phoneRows } = await runOneRequest("end");
  const day = ownerRows.rows.get(toDayKey(Date.now())) as Record<string, number>;
  assert.equal(day.requests, 1);
  assert.equal(day.bytes, utf8(req) + utf8(head) + utf8(chunk) + utf8(end));
  assert.ok(day.durationMs >= 0);
  assert.deepEqual(ownerRows.rows.get(toMonthKey(Date.now())), day);
  assert.deepEqual(owner.listUsage(Date.now()).day, { date: toUtcDate(Date.now()), ...day });
  assert.equal([...phoneRows.rows.keys()].some((k) => k.startsWith("usage-")), false);
});

test("a call the agent gave up on is still counted once", async () => {
  const { owner } = await runOneRequest("agent-gone");
  const { requests, bytes } = owner.listUsage(Date.now()).day;
  assert.equal(requests, 1);
  assert.equal(bytes, utf8(req) + utf8(head) + utf8(chunk));
});

test("a call that never reached the phone counts as admitted, with no bytes", async () => {
  const { owner } = await runOneRequest("never-sent");
  assert.deepEqual({ ...owner.listUsage(Date.now()).day, durationMs: 0 }, { date: toUtcDate(Date.now()), requests: 1, bytes: 0, durationMs: 0 });
});

test("an account keeps its usage when it links another phone, and both phones add to it", async () => {
  const world = buildAccount();
  await runOneRequest("end", world, "0123456789ab");
  await runOneRequest("end", world, "ba9876543210");
  const { day, month } = world.owner.listUsage(Date.now());
  for (const usage of [day, month]) {
    assert.equal(usage.requests, 2);
    assert.equal(usage.bytes, 2 * (utf8(req) + utf8(head) + utf8(chunk) + utf8(end)));
  }
});

test("stored usage holds only counts and durations: no bodies, paths, tokens or ids", async () => {
  const { ownerRows } = await runOneRequest("end");
  for (const [key, value] of ownerRows.rows) {
    if (!key.startsWith("usage-")) continue;
    assert.deepEqual(Object.keys(value as object).sort(), ["bytes", "durationMs", "requests"]);
    assert.doesNotMatch(JSON.stringify(value), /never stored|mcp|user_owner1|0123456789ab/);
  }
});

test("the account's records older than the retention period go when a new day is first counted", () => {
  const { ownerRows, owner } = buildAccount();
  const old = Date.now() - (USAGE_RETENTION_DAYS + 40) * DAY_MS;
  owner.recordUsage({ requests: 1, bytes: 1, durationMs: 1 }, old);
  owner.recordUsage({ requests: 1, bytes: 1, durationMs: 1 }, Date.now());
  assert.equal(ownerRows.rows.has(toDayKey(old)), false);
  assert.equal(ownerRows.rows.has(toMonthKey(old)), false);
});

test("an idle owner loses daily and monthly totals at their own deadlines, then stops waking", async (t) => {
  const { owner, ownerRows } = buildAccount();
  const daily = Date.UTC(2026, 10, 17) + USAGE_RETENTION_DAYS * DAY_MS;
  const monthly = Date.UTC(2026, 11, 1) + USAGE_RETENTION_DAYS * DAY_MS;
  t.mock.method(Date, "now", () => daily);
  owner.admitToolCall(at);
  owner.recordFileLinkRequest(at);
  assert.equal(ownerRows.alarms.at(-1), daily);
  await owner.alarm();
  assert.deepEqual([...ownerRows.rows.keys()], [toMonthKey(at)]);
  assert.equal(ownerRows.alarms.at(-1), monthly);
  ownerRows.alarms.length = 0;
  t.mock.method(Date, "now", () => monthly);
  await owner.alarm();
  assert.equal(ownerRows.rows.size, 0);
  assert.deepEqual(ownerRows.alarms, []);
});

test("a file link alone schedules expiry without waiting for another request", () => {
  const { owner, ownerRows } = buildAccount();
  owner.recordFileLinkRequest(at);
  assert.equal(ownerRows.alarms.at(-1), Date.UTC(2026, 10, 17) + USAGE_RETENTION_DAYS * DAY_MS);
});

test("deleting a phone bills its owner for the bytes and time of an open request", async () => {
  const { owner, env } = buildAccount();
  const phone = new PhoneSocket();
  const secret = "a".repeat(64);
  const auth = { secretHash: await sha256Hex(secret), created: 1 };
  const { ctx } = fixture({ id: "0123456789ab", owner: "user_owner1", auth }, [phone]);
  let now = at;
  const object = new PhoneDO(ctx as never, env as never, () => now);
  owner.admitToolCall(now);
  await object.fetch(new Request(`https://phone/gateway?id=${id}`, { headers: { Upgrade: "websocket" } }));
  const [request] = ctx.getWebSockets(GATEWAY_REQUEST_TAG) as WebSocket[];
  await object.webSocketMessage(request, req);
  await object.webSocketMessage(phone as unknown as WebSocket, head);
  now += 1234;
  assert.equal(await object.deletePhone(secret), true);
  await object.webSocketClose(request);
  assert.deepEqual(owner.listUsage(now).day, {
    date: toUtcDate(now), requests: 1, bytes: utf8(req) + utf8(head), durationMs: 1234,
  });
});
