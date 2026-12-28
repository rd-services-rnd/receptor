import assert from "node:assert/strict";
import { test } from "node:test";
import { forwardToOwnedPhone, PHONE_SILENCE_MS } from "../../src/gateway/gateway-forward.ts";
import { GatewayPurpose } from "../../src/gateway/gateway-frame.ts";
import {
  addConnectionRecord, buildSocketRecord, CALL_RECORDS_MAX, CallEnd, FILE_LINK_RECORDS_MAX, type CallRecord, type ConnectionRecord, PhoneSocketEnd, RECORD_LIFETIME_MS, SLOW_ANSWER_MS, SOCKET_RECORDS_MAX, TimeBand, toTimeBand,
} from "../../src/phone/connection-records.ts";
import { PHONE_ANSWER_TIMEOUT_MS } from "../../src/phone/phone-answer-check.ts";
import { SET_SUPPORT, SET_VERSION } from "../../src/sets/set-phone.ts";
import { createSetKey } from "../../src/sets/set-seal.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { phoneId } from "../support/gateway-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const OWNER = "user_owner1";
const SETS = { DEVICE_SET_KEY: createSetKey(), AGENT_SET: {} };
const SET_PHONE = { [SET_SUPPORT]: SET_VERSION, "Receptor-Platform": "android", "Receptor-App-Version": "0.3.2361" };

type World = Awaited<ReturnType<typeof setupWakeWorld>> & { points: AnalyticsEngineDataPoint[] };
type Frame = { t: string; id: string };

async function inWorld(run: (world: World) => Promise<void>, options: { hasIosToken?: boolean } = {}): Promise<void> {
  const points: AnalyticsEngineDataPoint[] = [];
  const world = await setupWakeWorld({ hasIosToken: options.hasIosToken ?? false, sets: { ...SETS, CALL_TOTALS: { writeDataPoint: (point: AnalyticsEngineDataPoint) => { points.push(point); } } } });
  try {
    await run({ ...world, points });
  } finally {
    world.restore();
  }
}

async function send(world: World, purpose = GatewayPurpose.DeviceSet, signal?: AbortSignal): Promise<Response> {
  const reply = await forwardToOwnedPhone(world.env as never, phoneId, OWNER, "POST", new URL("https://mcp.gateway.test/mcp?secret=1"), { authorization: "Bearer secret" }, '{"cmd":"receptor status"}', purpose, undefined, undefined, undefined, signal);
  assert.equal(reply.kind, "reply");
  return (reply as Extract<typeof reply, { kind: "reply" }>).res;
}

async function connectHolding(world: World) {
  const phone = await world.connectPhone(undefined, SET_PHONE);
  const held: Frame[] = [];
  phone.serverSocket.send = (data) => { held.push(JSON.parse(String(data)) as Frame); };
  const answer = (frame: object) => world.phoneObj.webSocketMessage(phone.serverSocket as never, JSON.stringify(frame));
  return { ...phone, held, answer };
}

async function listCalls(world: World): Promise<CallRecord[]> {
  return (await world.phoneObj.listConnectionRecords(OWNER)).filter((record) => record.kind === "call");
}

test("a call that is answered quickly is not kept", () => inWorld(async (world) => {
  await world.connectPhone(undefined, SET_PHONE);
  await (await send(world)).text();
  assert.deepEqual(await world.phoneObj.listConnectionRecords(OWNER), []);
}));

test("a slow answer is kept with bands and a request id, and nothing about what was asked", () => inWorld(async (world) => {
  const phone = await connectHolding(world);
  const startedAtMs = world.clock.nowMs;
  const pending = send(world);
  await world.clock.settle();
  const { id } = phone.held.find((frame) => frame.t === "req")!;
  await world.clock.advanceBy(PHONE_SILENCE_MS);
  await phone.answer({ t: "head", id: phone.held.at(-1)!.id, status: 200, headers: {} });
  await world.clock.advanceBy(SLOW_ANSWER_MS - PHONE_SILENCE_MS + 1);
  await phone.answer({ t: "head", id, status: 200, headers: {} });
  await phone.answer({ t: "end", id });
  await (await pending).text();
  assert.deepEqual(await listCalls(world), [{
    kind: "call", id, atMs: startedAtMs, purpose: "device-set", end: "answered", isSent: true, isWoken: false,
    firstFrame: "20s_1m", total: "20s_1m", phoneGap: "under_1s", socketAge: "under_1s",
  }]);
  assert.doesNotMatch(JSON.stringify([...world.phoneRows.rows.get(StorageKey.ConnectionRecords) as ConnectionRecord[]]), /secret|mcp|receptor status/);
}));

test("a phone that stops responding is kept as silent, with the socket that was dropped", () => inWorld(async (world) => {
  await connectHolding(world);
  const pending = send(world);
  await world.clock.advanceBy(PHONE_SILENCE_MS + PHONE_ANSWER_TIMEOUT_MS);
  assert.equal((await pending).status, 503);
  const records = await world.phoneObj.listConnectionRecords(OWNER);
  assert.deepEqual(records.map((record) => [record.kind, record.end]), [["call", "silent"], ["socket", "silent"]]);
}));

test("a phone that reconnects during a call leaves a closed call and a replaced socket, each once", () => inWorld(async (world) => {
  const first = await connectHolding(world);
  const pending = send(world);
  await world.clock.settle();
  await world.clock.advanceBy(3_000);
  await world.connectPhone(undefined, SET_PHONE);
  await world.phoneObj.webSocketClose(first.serverSocket as never, 4000, "replaced");
  assert.equal((await pending).status, 503);
  const records = await world.phoneObj.listConnectionRecords(OWNER);
  assert.deepEqual(records.map((record) => [record.kind, record.end]), [["call", "closed"], ["socket", "replaced"]]);
  assert.deepEqual(records[1], { kind: "socket", atMs: world.clock.nowMs, openedAtMs: world.clock.nowMs - 3_000, end: "replaced", closeCode: 4000, lasted: "1s_5s" });
}));

test("a socket the phone closes is kept with its close code", () => inWorld(async (world) => {
  const phone = await world.connectPhone(undefined, SET_PHONE);
  await world.clock.advanceBy(2 * 60_000);
  await world.phoneObj.webSocketClose(phone.serverSocket as never, 1006, "");
  const [record] = await world.phoneObj.listConnectionRecords(OWNER);
  assert.deepEqual([record.kind, record.end, record.kind === "socket" && record.closeCode, record.kind === "socket" && record.lasted], ["socket", PhoneSocketEnd.Lost, 1006, TimeBand.UnderFiveMinutes]);
}));

test("an agent that gives up before the answer cancels the call on the phone and is kept as having left", () => inWorld(async (world) => {
  const phone = await connectHolding(world);
  const caller = new AbortController();
  const pending = send(world, GatewayPurpose.DeviceSet, caller.signal);
  await world.clock.settle();
  caller.abort();
  await pending;
  await world.clock.settle();
  assert.equal(phone.held.at(-1)!.t, "cancel");
  assert.deepEqual((await listCalls(world)).map((record) => [record.end, record.isSent]), [[CallEnd.CallerLeft, true]]);
}));

test("an agent that gives up during the answer is kept as having left", () => inWorld(async (world) => {
  const phone = await connectHolding(world);
  const pending = send(world);
  await world.clock.settle();
  await phone.answer({ t: "head", id: phone.held.find((frame) => frame.t === "req")!.id, status: 200, headers: { "content-type": "text/event-stream" } });
  await (await pending).body!.cancel();
  await world.clock.settle();
  assert.deepEqual((await listCalls(world)).map((record) => record.end), [CallEnd.CallerLeft]);
}));

test("a phone that sleeps through its wake is kept as not waking", () => inWorld(async (world) => {
  const pending = send(world);
  await world.clock.advanceBy(20_000);
  await pending;
  await world.clock.settle();
  assert.deepEqual((await listCalls(world)).map((record) => [record.end, record.isWoken, record.isSent]), [[CallEnd.WakeTimeout, true, false]]);
}, { hasIosToken: true }));

test("a call for an offline phone is kept, but the dashboard's own reads are not", () => inWorld(async (world) => {
  await send(world, GatewayPurpose.Request);
  assert.deepEqual(await listCalls(world), []);
  await world.phoneObj.recordOfflineCall(OWNER);
  await world.phoneObj.recordOfflineCall("user_other");
  assert.deepEqual((await listCalls(world)).map((record) => record.end), [CallEnd.Offline]);
}));

test("an idle phone's history is deleted seven days after each entry, by the alarm alone", () => inWorld(async (world) => {
  const startMs = world.clock.nowMs;
  await world.phoneObj.recordOfflineCall(OWNER);
  await world.clock.advanceBy(60_000);
  await world.phoneObj.recordOfflineCall(OWNER);
  assert.deepEqual(world.phoneRows.alarms, [startMs + RECORD_LIFETIME_MS]);
  world.clock.nowMs = startMs + RECORD_LIFETIME_MS;
  await world.phoneObj.alarm();
  assert.equal((world.phoneRows.rows.get(StorageKey.ConnectionRecords) as unknown[]).length, 1);
  assert.equal(world.phoneRows.alarms.at(-1), startMs + 60_000 + RECORD_LIFETIME_MS);
  world.clock.nowMs += 60_000;
  await world.phoneObj.alarm();
  assert.equal(world.phoneRows.rows.has(StorageKey.ConnectionRecords), false);
}));

test("the history is shown and cleared for its own account only", () => inWorld(async (world) => {
  await world.phoneObj.recordOfflineCall(OWNER);
  assert.deepEqual(await world.phoneObj.listConnectionRecords("user_other"), []);
  assert.equal(await world.phoneObj.clearConnectionRecords("user_other"), false);
  assert.equal((await listCalls(world)).length, 1);
  assert.equal(await world.phoneObj.clearConnectionRecords(OWNER), true);
  assert.equal(world.phoneRows.rows.has(StorageKey.ConnectionRecords), false);
}));

for (const [how, end] of [
  ["the account is deleted", (world: World) => world.phoneObj.releaseRevokedOwner(OWNER, true)],
  ["the phone is unlinked", (world: World) => world.phoneObj.releaseOwner(OWNER)],
  ["the phone moves to another account", (world: World) => world.phoneObj.linkOwner("user_other")],
] as const) {
  test(`the history goes when ${how}, even if a socket closes afterwards`, () => inWorld(async (world) => {
    const phone = await world.connectPhone(undefined, SET_PHONE);
    await send(world, GatewayPurpose.Narrow);
    await world.phoneObj.webSocketClose(phone.serverSocket as never, 1006, "");
    assert.equal(world.phoneRows.rows.has(StorageKey.ConnectionRecords), true);
    await end(world);
    assert.equal(world.phoneRows.rows.has(StorageKey.ConnectionRecords), false);
  }));
}

test("busy sockets never push out calls, and each kind keeps its newest entries", () => {
  let records: ConnectionRecord[] = [];
  const call: CallRecord = { kind: "call", id: "", atMs: 1, purpose: GatewayPurpose.DeviceSet, end: CallEnd.Failed, isSent: true, isWoken: false, firstFrame: null, total: TimeBand.UnderSecond, phoneGap: null, socketAge: null };
  for (let i = 0; i < CALL_RECORDS_MAX + 5; i++) records = addConnectionRecord(records, { ...call, id: String(i) });
  for (let i = 0; i < SOCKET_RECORDS_MAX + 9; i++) records = addConnectionRecord(records, buildSocketRecord(null, PhoneSocketEnd.Lost, i, 2));
  assert.deepEqual(records.filter((record) => record.kind === "call").map((record) => record.id), Array.from({ length: CALL_RECORDS_MAX }, (_, i) => String(i + 5)));
  assert.equal(records.length, CALL_RECORDS_MAX + SOCKET_RECORDS_MAX);
});

test("file link requests never push out calls, and keep their newest entries", () => {
  const call: CallRecord = { kind: "call", id: "", atMs: 1, purpose: GatewayPurpose.DeviceSet, end: CallEnd.Offline, isSent: false, isWoken: false, firstFrame: null, total: TimeBand.UnderSecond, phoneGap: null, socketAge: null };
  let records: ConnectionRecord[] = [];
  for (let i = 0; i < CALL_RECORDS_MAX; i++) records = addConnectionRecord(records, { ...call, id: String(i) });
  for (let i = 0; i < CALL_RECORDS_MAX * 2; i++) records = addConnectionRecord(records, { ...call, id: `file${i}`, purpose: GatewayPurpose.FileLink });
  const ids = records.map((record) => record.kind === "call" ? record.id : "");
  assert.deepEqual(ids.slice(0, CALL_RECORDS_MAX), Array.from({ length: CALL_RECORDS_MAX }, (_, i) => String(i)));
  assert.deepEqual(ids.slice(CALL_RECORDS_MAX), Array.from({ length: FILE_LINK_RECORDS_MAX }, (_, i) => `file${CALL_RECORDS_MAX * 2 - FILE_LINK_RECORDS_MAX + i}`));
});

test("times are kept as bands", () => {
  assert.deepEqual([0, 999, 1_000, 19_999, 20_000, 60_000, 300_000, 3_600_000, 86_400_000].map(toTimeBand), ["under_1s", "under_1s", "1s_5s", "5s_20s", "20s_1m", "1m_5m", "5m_1h", "1h_1d", "over_1d"]);
});

test("a failure is counted without the phone, the account or the request id", () => inWorld(async (world) => {
  const phone = await connectHolding(world);
  const pending = send(world);
  await world.clock.settle();
  const { id } = phone.held.find((frame) => frame.t === "req")!;
  await phone.answer({ t: "end", id, failed: true });
  await pending;
  assert.deepEqual(world.points, [{ indexes: ["failed"], blobs: ["failed", "device-set", "android", "0.3.2361", "under_1s", "under_1s"], doubles: [1] }]);
}));
