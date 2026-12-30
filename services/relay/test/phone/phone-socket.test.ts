import { PhoneResult } from "../../src/api/owner-api.ts";
import { makeNarrowTestKeys } from "../support/narrow-keys.ts";
import { FakeClock } from "../support/wake-world.ts";
import { NarrowKind } from "../../src/owner/narrow-command.ts";
import { ApnsEnvironment } from "../../src/phone/push-token.ts";
import { test, type TestContext } from "node:test";
import assert from "node:assert/strict";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { buildRouteTag } from "../../src/gateway/gateway-route.ts";
import { sha256Hex } from "../../src/shared/logic.ts";

const secret = "a".repeat(64);
const authorization = `Bearer 0123456789ab.${secret}`;

function buildSocket() {
  const sent: unknown[] = [];
  const closed: unknown[] = [];
  return { sent, closed, send: (text: string) => { sent.push(text); }, close: (code: number, reason: string) => { closed.push([code, reason]); } };
}

async function withSocketPair<T>(run: (pair: { client: object; server: ReturnType<typeof buildSocket> }) => Promise<T>): Promise<T> {
  const client = { side: "client" };
  const server = buildSocket();
  const original = { pair: globalThis.WebSocketPair, response: globalThis.Response };
  globalThis.WebSocketPair = class { 0 = client; 1 = server; } as never;
  globalThis.Response = class { constructor(readonly body: unknown, readonly init: { status: number; webSocket: unknown }) {} } as never;
  try { return await run({ client, server }); } finally { Object.assign(globalThis, { WebSocketPair: original.pair, Response: original.response }); }
}

function readSent(server: ReturnType<typeof buildSocket>): unknown[] {
  return server.sent.map((text) => JSON.parse(String(text)));
}

async function openPhoneSocket(initial: Record<string, unknown>): Promise<unknown[]> {
  const f = fixture({ id: "0123456789ab", auth: { secretHash: await sha256Hex(secret), created: 1 }, ...initial });
  const request = new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } });
  return withSocketPair(async ({ server }) => {
    await new PhoneDO(f.ctx, {}).fetch(request);
    return readSent(server);
  });
}

test("the phone's socket replaces the one before it and is accepted under the phone tag, with only the owner link sent to the phone", async () => {
  const older = buildSocket();
  const f = fixture({ id: "0123456789ab", auth: { secretHash: await sha256Hex(secret), created: 1 } }, [older]);
  const phone = new PhoneDO(f.ctx, {});
  const request = new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } });
  await withSocketPair(async ({ client, server }) => {
    const reply = await phone.fetch(request) as unknown as { init: { status: number; webSocket: unknown } };
    assert.equal(reply.init.status, 101);
    assert.equal(reply.init.webSocket, client);
    assert.deepEqual(f.ctx.getWebSockets("phone").at(-1), server);
    assert.deepEqual(readSent(server), [{ t: "owner", linked: false }]);
  });
  assert.deepEqual(older.sent, []);
  assert.deepEqual(older.closed, [[4000, "replaced"]]);
  assert.deepEqual(f.alarms, []);
});

test("a frame from the phone that is not a reply to a gateway request is ignored and changes nothing", async () => {
  const ws = buildSocket();
  const f = fixture({ id: "0123456789ab", auth: { secretHash: await sha256Hex(secret), created: 1 } }, [ws]);
  const phone = new PhoneDO(f.ctx, {});
  const before = structuredClone(Object.fromEntries(f.rows));
  const frames: (string | ArrayBuffer)[] = ['{"t":"move"}', '{"t":"up"}', '{"t":"sleep"}', '{"t":"down","error":"x"}', '{"t":"hello","host":"h"}', '{"t":"wake"}', "not json", "", new ArrayBuffer(4)];
  for (const frame of frames) await phone.webSocketMessage(ws as never, frame);
  assert.deepEqual(Object.fromEntries(f.rows), before);
  assert.deepEqual(f.trace.filter((entry) => Array.isArray(entry) && ["put", "delete"].includes(String(entry[0]))), []);
  assert.deepEqual(f.alarms, []);
  assert.deepEqual(ws.sent, []);
  assert.deepEqual(ws.closed, []);
});

test("a phone on a gateway is told its routing prefix as soon as its socket is accepted", async () => {
  const id = "0123456789ab";
  const f = fixture({ id, auth: { secretHash: await sha256Hex(secret), created: 1 } });
  const env = { ZONE: "example.test", GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: "test-route-key" };
  const phone = new PhoneDO(f.ctx, env as never);
  const request = new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } });
  await withSocketPair(async ({ server }) => {
    await phone.fetch(request);
    assert.deepEqual(readSent(server), [{ t: "route", prefix: `${id}.${await buildRouteTag(id, env.GATEWAY_ROUTE_KEY)}.`, connectionReady: true }, { t: "owner", linked: false }]);
  });
});

test("a phone is told no routing prefix while the gateway is not configured", async () => {
  const f = fixture({ id: "0123456789ab", auth: { secretHash: await sha256Hex(secret), created: 1 } });
  const request = new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } });
  for (const env of [{ ZONE: "example.test", GATEWAY_HOST: "mcp.gateway.test" }, { ZONE: "example.test", GATEWAY_ROUTE_KEY: "test-route-key" }]) {
    await withSocketPair(async ({ server }) => {
      await new PhoneDO(f.ctx, env as never).fetch(request);
      assert.deepEqual(readSent(server), [{ t: "owner", linked: false }]);
    });
  }
});

test("a phone an account owns is told so as soon as its socket is accepted", async () => {
  assert.deepEqual(await openPhoneSocket({ owner: "user_owner1" }), [{ t: "owner", linked: true }]);
});

test("a phone another phone replaced is told no account owns it as soon as its socket is accepted", async () => {
  assert.deepEqual(await openPhoneSocket({ replacedBy: "fedcba987654" }), [{ t: "owner", linked: false }]);
});

test("only the phone's own account can ask it to end a connection", async () => {
  const { ctx, rows } = fixture({ id: "0123456789ab", owner: "account" });
  const phone = new PhoneDO(ctx, {});
  assert.equal(await phone.queueOwnerEnding("other", "agent42", NarrowKind.Revoke), false);
  assert.equal(rows.has("pending_revocations"), false);
  assert.equal(await phone.queueOwnerEnding("account", "agent42", NarrowKind.Revoke), true);
  assert.deepEqual(rows.get("pending_revocations"), ["agent42"]);
});

test("an unlinked phone receives its pending revoke until it confirms application", async () => {
  const env = { RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText };
  const f = fixture({ id: "0123456789ab", auth: { secretHash: await sha256Hex(secret), created: 1 }, owner: "account" });
  const phone = new PhoneDO(f.ctx, env);
  assert.equal(await phone.queueEnding("agent42", NarrowKind.Revoke), true);
  await phone.releaseOwner("account");
  const request = new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } });
  const reconnect = () => withSocketPair(async ({ server }) => {
    const next = new PhoneDO(f.ctx, env);
    await next.fetch(request);
    const frame = readSent(server).find((m): m is { path: string; body: string; id: string } =>
      !!m && typeof m === "object" && "path" in m && m.path === "/narrow");
    return { next, server, frame };
  });
  const first = await reconnect();
  assert.ok(first.frame);
  assert.equal(JSON.parse(first.frame.body).ref, "agent42");
  await first.next.webSocketClose(first.server as never);
  const { next, server, frame } = await reconnect();
  assert.ok(frame);
  assert.notEqual(frame.id, first.frame.id);
  await answerNarrow(next, server, frame.id);
  assert.equal((await reconnect()).frame, undefined);
});

async function answerNarrow(phone: InstanceType<typeof PhoneDO>, socket: ReturnType<typeof buildSocket>, id: string, result = "applied") {
  for (const part of [{ t: "head", status: 200, headers: {} }, { t: "chunk", data: JSON.stringify({ result }) }, { t: "end" }]) {
    await phone.webSocketMessage(socket as never, JSON.stringify({ ...part, id }));
  }
}

async function livePhone(t: TestContext) {
  const clock = new FakeClock();
  t.mock.method(globalThis, "setTimeout", clock.setTimeout);
  t.mock.method(globalThis, "clearTimeout", clock.clearTimeout);
  const env = { RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText };
  const socket = buildSocket();
  const f = fixture({ id: "0123456789ab", owner: "account" }, [socket]);
  const phone = new PhoneDO(f.ctx, env);
  return { phone, socket, clock, f };
}

test("unanswered live revokes stop after three retries and survive for reconnect", async t => {
  const { phone, socket, clock, f } = await livePhone(t);
  for (const ref of ["agent42", "agent42", "agent44"]) assert.ok(await phone.queueEnding(ref, NarrowKind.Revoke));
  await clock.advanceBy(4999);
  assert.equal(socket.sent.length, 1);
  await clock.advanceBy(180000);
  const refs = socket.sent.map(text => JSON.parse(JSON.parse(String(text)).body).ref);
  assert.deepEqual(refs, ["agent42", "agent42", "agent42", "agent42", "agent44", "agent44", "agent44", "agent44"]);
  assert.deepEqual(f.rows.get("pending_revocations"), ["agent42", "agent44"]);
  await phone.queueEnding("agent45", NarrowKind.Revoke);
  await phone.webSocketClose(socket as never);
  const sentWhileOpen = socket.sent.length;
  await clock.advanceBy(60000);
  assert.equal(socket.sent.length, sentWhileOpen);
});

test("a delayed confirmation for the first delivery cancels later retries on that socket", async t => {
  const { phone, socket, clock, f } = await livePhone(t);
  await phone.queueEnding("agent42", NarrowKind.Revoke);
  await clock.advanceBy(14999);
  assert.equal(socket.sent.length, 2);
  await answerNarrow(phone, socket, JSON.parse(String(socket.sent[0])).id);
  assert.equal(f.rows.has("pending_revocations"), false);
  await clock.advanceBy(60000);
  assert.equal(socket.sent.length, 2);
});

test("a disconnect the phone refuses is reported as refused and stays pending", async t => {
  const { phone, socket, clock, f } = await livePhone(t);
  await phone.queueEnding("agent42", NarrowKind.Revoke);
  await clock.advanceBy(0);
  const ending = phone.waitForEnding("agent42", NarrowKind.Revoke);
  await clock.waitForTimer(8000);
  await answerNarrow(phone, socket, JSON.parse(String(socket.sent[0])).id, "refused");
  assert.equal(await ending, PhoneResult.Refused);
  assert.deepEqual(f.rows.get("pending_revocations"), ["agent42"]);
});

test("a signed-out grant stays a sign-out when delivery retries on the live socket", async t => {
  const { phone, socket, clock, f } = await livePhone(t);
  await phone.queueEnding("agent42", NarrowKind.SignOut);
  await clock.advanceBy(4000);
  assert.equal(socket.sent.length, 1);
  const command = JSON.parse(JSON.parse(String(socket.sent[0])).body);
  assert.equal(command.kind, "sign_out");
  assert.equal(command.ref, "agent42");
  await answerNarrow(phone, socket, JSON.parse(String(socket.sent[0])).id);
  await clock.advanceBy(60000);
  assert.equal(socket.sent.length, 1);
  assert.equal(f.rows.has("pending_revocations"), false);
});

test("deleting the owner retires an offline address but delivers its last disconnect", async () => {
  const env = { RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText };
  const id = "0123456789ab";
  const f = fixture({ id, auth: { secretHash: await sha256Hex(secret), created: 1 }, owner: "account", pushToken: {}, seen: {} });
  const phone = new PhoneDO(f.ctx, env);
  assert.equal(phone.queueEnding("agent42", NarrowKind.Revoke), true);
  await phone.releaseRevokedOwner("account", true);
  for (const key of ["auth", "id", "owner", "pushToken", "seen"]) assert.equal(f.rows.has(key), false, key);
  assert.equal(await phone.isEnrolled(secret), false);
  assert.deepEqual(await phone.linkOwner("new"), { kind: "unknown" });
  assert.equal(await phone.init(id, "other"), false);
  const request = (value: string) => new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: value } });
  const next = new PhoneDO(f.ctx, env);
  assert.equal((await next.fetch(request(authorization.replace(secret, "b".repeat(64))))).status, 401);
  await withSocketPair(async ({ server }) => {
    await next.fetch(request(authorization));
    const [frame] = readSent(server) as { id: string; path: string; body: string }[];
    assert.equal(frame.path, "/narrow");
    assert.equal(JSON.parse(frame.body).ref, "agent42");
    await answerNarrow(next, server, frame.id);
  });
  assert.deepEqual([...f.rows.keys()], ["retired"]);
  assert.equal((await next.fetch(request(authorization))).status, 401);
});

test("deletion cannot retire a reassigned address", async () => {
  const data = { id: "0123456789ab", owner: "new", pushToken: {}, auth: { secretHash: await sha256Hex(secret), created: 1 } };
  const f = fixture(data);
  const phone = new PhoneDO(f.ctx, {} as never);
  await phone.releaseRevokedOwner("old", true);
  assert.deepEqual(Object.fromEntries(f.rows), data);
  await phone.releaseRevokedOwner("new", true);
  assert.deepEqual([...f.rows.keys()], ["retired"]);
});

test("an in-flight push registration cannot recreate a retired phone", async () => {
  const f = fixture({ id: "0123456789ab", owner: "account", auth: { secretHash: await sha256Hex(secret), created: 1 } });
  const phone = new PhoneDO(f.ctx, {} as never);
  const saving = phone.savePushToken(secret, {
    platform: "ios", apnsToken: "b".repeat(64), apnsEnv: ApnsEnvironment.Sandbox, bundleId: "test.app",
  });
  await phone.releaseRevokedOwner("account", true);
  assert.equal(await saving, false);
  assert.deepEqual([...f.rows.keys()], ["retired"]);
});

test("the retirement alarm erases offline disconnects after ninety days and never frees the address", async () => {
  const id = "0123456789ab";
  const f = fixture({ id, owner: "account", auth: { secretHash: await sha256Hex(secret), created: 1 } });
  let now = Date.now();
  const phone = new PhoneDO(f.ctx, {} as never, () => now);
  assert.equal(phone.queueEnding("agent42", NarrowKind.Revoke), true);
  await phone.releaseRevokedOwner("account", true);
  const deadline = now + 90 * 86400000;
  assert.deepEqual(f.alarms, [deadline]);
  now = deadline - 1;
  await phone.alarm();
  assert.equal(f.rows.has("retired_disconnect"), true);
  assert.equal(f.alarms.at(-1), deadline);
  now = deadline;
  const request = new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } });
  assert.equal((await phone.fetch(request)).status, 401);
  await phone.alarm();
  await phone.alarm();
  assert.deepEqual([...f.rows.keys()], ["retired"]);
  const restarted = new PhoneDO(f.ctx, {} as never);
  assert.equal(await restarted.init(id, "another"), false);
  assert.equal(await restarted.isEnrolled(secret), false);
  assert.deepEqual(await restarted.linkOwner("new"), { kind: "unknown" });
  assert.equal((await restarted.fetch(request)).status, 401);
});
