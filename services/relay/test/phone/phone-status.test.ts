import { StorageKey } from "../../src/storage/storage-key.ts";
import { buildSocketRecord, PhoneSocketEnd } from "../../src/phone/connection-records.ts";
import { forwardCall } from "../support/forward-call.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath, type Overview, type PhoneHistoryReply } from "../../src/api/owner-api.ts";
import { fixture, OwnerDO, PhoneDO } from "../support/durable-objects.ts";
import {
  addRelayRefusal, buildPhoneSeen, clearRelayRefusalCounts, parseAppVersion, parseDeviceName, parseStoredPhoneSeen, parseStoredRelayRefusals, RelayRefusalKind,
} from "../../src/phone/phone-status.ts";
import { relayReplyWithRefusal } from "../../src/gateway/gateway-forward.ts";
import { GatewayClose } from "../../src/gateway/gateway-frame.ts";
import { sha256Hex } from "../../src/shared/logic.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { buildWorld, linkOwnerPhone, namespace, ownerCookie, phoneId, RedirectingPhone, worker, type Frame } from "../support/gateway-world.ts";
import { FAIR_USE } from "../../src/usage/limits.ts";
import { routed as routedFileLink } from "../support/file-link-world.ts";

const secret = "a".repeat(64);
const NOW = 1_764_550_000_000;

test("an app version and a device name are kept only when they read cleanly", () => {
  assert.equal(parseAppVersion("0.3.975"), "0.3.975");
  for (const bad of [null, "", " 0.3", "0.3 beta", "x".repeat(33), "<b>", "1.0\n"]) assert.equal(parseAppVersion(bad), null, String(bad));
  assert.equal(parseDeviceName("  Pixel 9 "), "Pixel 9");
  assert.equal(parseDeviceName("Galaxy Tab S9 (work)"), "Galaxy Tab S9 (work)");
  for (const bad of [null, "", "   ", "Pixel\u202E9", "Pixel\n9", "a".repeat(65), "x\u200By"]) assert.equal(parseDeviceName(bad), null, String(bad));
  const headers = new Headers({ "Receptor-App-Version": "0.3.975", "Receptor-Device-Name": "Pixel 9", "Receptor-Platform": "android" });
  assert.deepEqual(buildPhoneSeen(headers, NOW), { lastSeenMs: NOW, appVersion: "0.3.975", deviceName: "Pixel 9", platform: "android" });
  assert.equal(buildPhoneSeen(new Headers({ "Receptor-Platform": "ios" }), NOW).platform, "ios");
  assert.deepEqual(buildPhoneSeen(new Headers(), NOW), { lastSeenMs: NOW, appVersion: null, deviceName: null });
});

test("invalid platforms are dropped from the socket and stored presence", () => {
  assert.equal(buildPhoneSeen(new Headers({ "receptor-platform": "ios, android" }), NOW).platform, undefined);
  assert.equal(parseStoredPhoneSeen({ lastSeenMs: NOW, platform: 1 })?.platform, undefined);
});

test("stored values read back from storage are checked, and anything unreadable is dropped", () => {
  assert.deepEqual(parseStoredPhoneSeen({ lastSeenMs: NOW, appVersion: "0.3.1", deviceName: "Tab" }), { lastSeenMs: NOW, appVersion: "0.3.1", deviceName: "Tab" });
  assert.deepEqual(parseStoredPhoneSeen({ lastSeenMs: NOW, appVersion: "bad version", deviceName: 4 }), { lastSeenMs: NOW, appVersion: null, deviceName: null });
  for (const bad of [null, "x", { lastSeenMs: -1 }, { lastSeenMs: 1.5 }, {}]) assert.equal(parseStoredPhoneSeen(bad), null);
  assert.deepEqual(parseStoredRelayRefusals({
    offline: { latestMs: NOW, count: 3 }, no_answer: { latestMs: NOW, count: 0 }, earlier: { latestMs: NOW, count: 1 },
  }), { offline: { latestMs: NOW, count: 3 }, no_answer: { latestMs: NOW, count: 0 } });
  assert.deepEqual(parseStoredRelayRefusals("x"), {});
});

test("each refusal overwrites the latest time of its kind and adds one to its count", () => {
  const once = addRelayRefusal({}, RelayRefusalKind.Offline, NOW);
  const twice = addRelayRefusal(once, RelayRefusalKind.Offline, NOW + 5);
  const other = addRelayRefusal(twice, RelayRefusalKind.NoAnswer, NOW + 9);
  assert.deepEqual(other, { offline: { latestMs: NOW + 5, count: 2 }, no_answer: { latestMs: NOW + 9, count: 1 } });
});

test("counts stored before the over-limit kind still read, the new kind starts at one, and clearing zeroes it with the rest", () => {
  const stored = parseStoredRelayRefusals({ offline: { latestMs: NOW, count: 3 } });
  const counted = addRelayRefusal(stored, RelayRefusalKind.OverLimit, NOW + 5);
  assert.deepEqual(counted, { offline: { latestMs: NOW, count: 3 }, over_limit: { latestMs: NOW + 5, count: 1 } });
  assert.deepEqual(clearRelayRefusalCounts(parseStoredRelayRefusals(counted)), { offline: { latestMs: NOW, count: 0 }, over_limit: { latestMs: NOW + 5, count: 0 } });
});

function buildSocket() {
  return { sent: [] as unknown[], closed: [] as unknown[], send(text: unknown) { this.sent.push(text); }, close(code: number, reason: string) { this.closed.push([code, reason]); } };
}

async function buildPhone(rows: Record<string, unknown> = {}, sockets: unknown[] = []) {
  const f = fixture({ id: phoneId, auth: { secretHash: await sha256Hex(secret), created: 1 }, owner: "user_owner1", ...rows }, sockets);
  let now = NOW;
  const phone = new PhoneDO(f.ctx, {}, () => now);
  return { f, phone, advance: (ms: number) => { now += ms; } };
}

test("the phone's socket saves when it was seen, its app version and its name, and closing it saves the last seen time", async () => {
  const sockets: unknown[] = [];
  const { f, phone, advance } = await buildPhone({}, sockets);
  const original = { pair: globalThis.WebSocketPair, response: globalThis.Response };
  const server = buildSocket();
  globalThis.WebSocketPair = class { 0 = {}; 1 = server; } as never;
  globalThis.Response = class { constructor(readonly body: unknown, readonly init: unknown) {} } as never;
  try {
    await phone.fetch(new Request("https://api.example.test/v1/phone", {
      headers: { Upgrade: "websocket", Authorization: `Bearer ${phoneId}.${secret}`, "Receptor-App-Version": "0.3.975", "Receptor-Device-Name": "Pixel 9", "Receptor-Platform": "android" },
    }));
  } finally { Object.assign(globalThis, { WebSocketPair: original.pair, Response: original.response }); }
  assert.deepEqual(f.rows.get("seen"), { lastSeenMs: NOW, appVersion: "0.3.975", deviceName: "Pixel 9", platform: "android" });
  assert.deepEqual(await phone.findPhoneStatus("user_owner1"), { isConnected: true, lastSeenMs: NOW, appVersion: "0.3.975", deviceName: "Pixel 9", platform: "android", refusals: {}, agentsToDrop: 0 });
  advance(60_000);
  sockets.length = 0;
  await phone.webSocketClose(server as never);
  assert.deepEqual(f.rows.get("seen"), { lastSeenMs: NOW + 60_000, appVersion: "0.3.975", deviceName: "Pixel 9", platform: "android" });
  advance(60_000);
  assert.deepEqual(await phone.findPhoneStatus("user_owner1"), { isConnected: false, lastSeenMs: NOW + 60_000, appVersion: "0.3.975", deviceName: "Pixel 9", platform: "android", refusals: {}, agentsToDrop: 0 });
});

test("relay refusals count up per kind, show only to the phone's owner and clear only for the phone's owner", async () => {
  const { f, phone, advance } = await buildPhone();
  await phone.saveRelayRefusal(RelayRefusalKind.Offline);
  advance(1000);
  await phone.saveRelayRefusal(RelayRefusalKind.Offline);
  await phone.saveRelayRefusal(RelayRefusalKind.NoAnswer);
  assert.deepEqual((await phone.findPhoneStatus("user_owner1"))!.refusals, { offline: { latestMs: NOW + 1000, count: 2 }, no_answer: { latestMs: NOW + 1000, count: 1 } });
  assert.equal(await phone.findPhoneStatus("user_other"), null);
  assert.equal(await phone.clearRelayRefusalCounts("user_other"), false);
  assert.equal((f.rows.get("relayRefusals") as Record<string, { count: number }>).offline.count, 2);
  assert.equal(await phone.clearRelayRefusalCounts("user_owner1"), true);
  assert.deepEqual((await phone.findPhoneStatus("user_owner1"))!.refusals, { offline: { latestMs: NOW + 1000, count: 0 }, no_answer: { latestMs: NOW + 1000, count: 0 } });
  await phone.saveRelayRefusal(RelayRefusalKind.Offline);
  assert.deepEqual((await phone.findPhoneStatus("user_owner1"))!.refusals.offline, { latestMs: NOW + 1000, count: 1 });
  assert.deepEqual((await phone.findPhoneStatus("user_owner1"))!.lastSeenMs, null);
});

for (const [how, leave] of [
  ["is unlinked and linked again", async (phone: InstanceType<typeof PhoneDO>) => { await phone.releaseOwner("user_owner1"); await phone.linkOwner("user_other"); }],
  ["moves to another account", (phone: InstanceType<typeof PhoneDO>) => phone.linkOwner("user_other")],
] as const) {
  test(`a new owner sees none of the earlier owner's refusals when the phone ${how}`, async () => {
    const { phone } = await buildPhone();
    await phone.saveRelayRefusal(RelayRefusalKind.Offline);
    await leave(phone);
    assert.deepEqual((await phone.findPhoneStatus("user_other"))!.refusals, {});
  });
}

test("a phone with no Receptor address saves no refusal", async () => {
  const f = fixture({});
  await new PhoneDO(f.ctx, {}).saveRelayRefusal(RelayRefusalKind.Offline);
  assert.equal(f.rows.size, 0);
});

import { FakeGatewaySocket } from "../support/fake-gateway-socket.ts";

test("the relay names its own refusals: no answer on time out, offline only when the object closes for that, none for a phone's reply", async () => {
  const timedOut = await relayReplyWithRefusal(new FakeGatewaySocket(), ["frame"], { replyTimeoutMs: 10, keepAliveMs: 60_000 });
  assert.deepEqual([timedOut.res.status, timedOut.refusal], [504, RelayRefusalKind.NoAnswer]);
  const closing = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(closing, ["frame"], { replyTimeoutMs: 60_000, keepAliveMs: 60_000 });
  closing.emitClose(GatewayClose.PhoneOffline);
  const closed = await pending;
  assert.deepEqual([closed.res.status, closed.refusal], [503, RelayRefusalKind.Offline]);
  for (const code of [GatewayClose.OverLimit, GatewayClose.FrameTooLarge, GatewayClose.WrongRequest]) {
    const other = new FakeGatewaySocket();
    const otherPending = relayReplyWithRefusal(other, ["frame"], { replyTimeoutMs: 60_000, keepAliveMs: 60_000 });
    other.emitClose(code);
    const otherClosed = await otherPending;
    assert.deepEqual([otherClosed.res.status, otherClosed.refusal], [503, null], String(code));
  }
  const answering = new FakeGatewaySocket();
  const answered = relayReplyWithRefusal(answering, ["frame"], { replyTimeoutMs: 60_000, keepAliveMs: 60_000 });
  answering.emit("message", JSON.stringify({ t: "head", id: "0123456789abcdef0123456789abcdef", status: 401, headers: {} }));
  const reply = await answered;
  assert.deepEqual([reply.res.status, reply.refusal], [401, null]);
  await reply.res.body?.cancel();
});

class GonePhone extends RedirectingPhone {
  override send(sent: string | Uint8Array) {
    if (typeof sent === "string") this.frames.push(JSON.parse(sent) as Frame);
    queueMicrotask(() => { for (const l of this.listeners.close ?? []) (l as (event: { code: number }) => void)({ code: GatewayClose.PhoneOffline }); });
  }
}

async function mcpCall(env: Record<string, unknown>): Promise<Response> {
  return forwardCall(env, phoneId, GATEWAY_ORIGIN);
}

test("an agent's call the phone can't take is counted as offline on the phone's relay values, and the owner reads them", async () => {
  const { env, phoneRows } = await buildWorld(undefined, null, new GonePhone(""));
  await linkOwnerPhone(env);
  assert.equal((await mcpCall(env)).status, 503);
  assert.equal((await mcpCall(env)).status, 503);
  const stored = phoneRows.rows.get("relayRefusals") as Record<string, { count: number }>;
  assert.equal(stored.offline.count, 2);
  const res = await worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Overview, { headers: { Cookie: await ownerCookie() } }), env as never);
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("cache-control"), "no-store");
  const { phones } = await res.json() as Overview;
  assert.deepEqual(phones.map((d) => [d.id, d.isConnected, d.refusals.offline?.count]), [[phoneId, false, 2]]);
  const other = await worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Overview, { headers: { Cookie: await ownerCookie("user_other") } }), env as never);
  assert.deepEqual((await other.json() as Overview).phones, []);
});

async function clear(env: Record<string, unknown>, body: string, cookie: string): Promise<Response> {
  const headers = { Origin: GATEWAY_ORIGIN, "Content-Type": "application/json", Cookie: cookie };
  return worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.ClearPhone, { method: "POST", headers, body }), env as never);
}

test("clearing the relay's counts needs a valid request for one of the account's own phones", async () => {
  const { env, phoneRows, phone } = await buildWorld();
  await linkOwnerPhone(env);
  phoneRows.rows.set("relayRefusals", { offline: { latestMs: NOW, count: 4 } });
  const cookie = await ownerCookie();
  const body = JSON.stringify({ phoneId, what: "refusals" });
  for (const bad of ["x", "{}", JSON.stringify({ phoneId, what: "refusals", more: 1 }), JSON.stringify({ phoneId, what: "everything" }), JSON.stringify({ phoneId: "XYZ", what: "refusals" })]) {
    assert.equal((await clear(env, bad, cookie)).status, 400, bad);
  }
  assert.equal((await clear(env, body, await ownerCookie("user_other"))).status, 404);
  assert.deepEqual(phoneRows.rows.get("relayRefusals"), { offline: { latestMs: NOW, count: 4 } });
  const cleared = await clear(env, body, cookie);
  assert.equal(cleared.status, 200);
  assert.deepEqual(await cleared.json(), { isDone: true });
  assert.deepEqual(phoneRows.rows.get("relayRefusals"), { offline: { latestMs: NOW, count: 0 } });
  assert.deepEqual(phone.frames, []);
});

test("the owner reads the phone's connection history and clears it, and another account can do neither", async () => {
  const { env, phoneRows } = await buildWorld();
  await linkOwnerPhone(env);
  const record = buildSocketRecord(NOW - 2_000, PhoneSocketEnd.Lost, 1006, Date.now());
  phoneRows.rows.set(StorageKey.ConnectionRecords, [record]);
  const readHistory = async (cookie: string) => (await (await worker.fetch(new Request(`${GATEWAY_ORIGIN}${ApiPath.PhoneHistory}?phone=${phoneId}`, { headers: { Cookie: cookie } }), env as never)).json() as Partial<PhoneHistoryReply>).records;
  const cookie = await ownerCookie();
  const other = await ownerCookie("user_other");
  const body = JSON.stringify({ phoneId, what: "history" });
  assert.deepEqual(await readHistory(cookie), [record]);
  assert.equal(await readHistory(other), undefined);
  assert.equal((await clear(env, body, other)).status, 404);
  assert.deepEqual(await readHistory(cookie), [record]);
  assert.equal((await clear(env, body, cookie)).status, 200);
  assert.deepEqual(await readHistory(cookie), []);
});

test("a phone with no device name has one name on the dashboard's phone list and on the linking page", async () => {
  const { env } = await buildWorld();
  await linkOwnerPhone(env);
  const cookie = await ownerCookie();
  const name = `Phone ending ${phoneId.slice(-4)}`;
  const { phones } = await (await worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Overview, { headers: { Cookie: cookie } }), env as never)).json() as Overview;
  assert.deepEqual(phones.map((phone) => [phone.id, phone.name]), [[phoneId, name]]);
  const linkPage = await (await worker.fetch(new Request(`${GATEWAY_ORIGIN}/link`, { headers: { Cookie: cookie } }), env as never)).text();
  assert.ok(linkPage.includes(`Replace ${name}</span>`));
});

async function buildOverLimitWorld() {
  const world = await buildWorld();
  await linkOwnerPhone(world.env);
  world.env.PHONE = namespace(() => Object.assign(new PhoneDO(world.phoneRows.ctx, world.env, () => NOW), {
    fetch(this: InstanceType<typeof PhoneDO>, url: string, init?: RequestInit) { return PhoneDO.prototype.fetch.call(this, new Request(url, init)); },
  }));
  const owner = (world.env.OWNER as { get: (name: string) => InstanceType<typeof OwnerDO> }).get("user_owner1");
  owner.recordUsage({ requests: 1, bytes: FAIR_USE.bytesPerMonth, durationMs: 0 }, NOW);
  return world;
}

function readOverLimitCount(rows: Map<string, unknown>): number | undefined {
  return (rows.get("relayRefusals") as Record<string, { count: number }> | undefined)?.over_limit?.count;
}

test("an agent's call refused for the account's fair-use limit is counted on its phone, and the owner's overview lists it", async () => {
  const { env, phoneRows } = await buildOverLimitWorld();
  assert.equal((await mcpCall(env)).status, 429);
  assert.equal((await mcpCall(env)).status, 429);
  assert.equal(readOverLimitCount(phoneRows.rows), 2);
  const cookie = await ownerCookie();
  const overview = await (await worker.fetch(new Request(`${GATEWAY_ORIGIN}/api/overview`, { headers: { Cookie: cookie } }), env as never)).json() as Overview;
  assert.deepEqual(overview.phones.map(({ refusals }) => refusals), [{ over_limit: { latestMs: NOW, count: 2 } }]);
});

test("only an agent's own calls count as over the limit: file links refused for a limit don't", async () => {
  const { env, phoneRows } = await buildOverLimitWorld();
  assert.equal((await worker.fetch(new Request(`${GATEWAY_ORIGIN}/f/${await routedFileLink()}/a.txt`), env as never)).status, 429);
  assert.equal(phoneRows.rows.has("relayRefusals"), false);
});

test("only the current owner can set a picker name, hide a phone or unlink it", async () => {
  const { ctx } = fixture({ owner: "account" });
  const phone = new PhoneDO(ctx, {});
  assert.equal(await phone.savePickerChoice("other", "Kitchen", true), false);
  assert.equal(await phone.savePickerChoice("account", "Bad\nname", true), false);
  assert.ok(await phone.savePickerChoice("account", "Kitchen", true));
  const saved = await new PhoneDO(ctx, {}).findPhoneStatus("account", true);
  assert.equal(saved?.deviceName, "Kitchen");
  assert.equal(saved?.hidden, true);
  assert.equal((await phone.findPhoneStatus("account"))?.deviceName, null);
  assert.equal(await phone.releaseOwner("other"), false);
  assert.ok(await phone.releaseOwner("account"));
  assert.equal(await phone.findPhoneStatus("account"), null);
});
