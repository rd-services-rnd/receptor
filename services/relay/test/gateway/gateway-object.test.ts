import { test } from "node:test";
import { enablePhoneUpgrades, PhoneSocket } from "../support/phone-upgrades.ts";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { BinaryKind, buildBinaryFrame } from "../../src/gateway/gateway-binary.ts";
import { GATEWAY_FRAME_MAX_BYTES, GATEWAY_REQUEST_TAG, GatewayClose, REPLY_WINDOW_BYTES, toRequestTag } from "../../src/gateway/gateway-frame.ts";
import { toWireData } from "../support/wire-data.ts";

const id = "0123456789abcdef0123456789abcdef";
const other = "fedcba9876543210fedcba9876543210";

enablePhoneUpgrades();

const WITHIN = { state: { kind: "within" }, isNoticeDue: false };

function setUp(phoneOnline = true, getOwner: (account: string) => unknown = () => ({ isBlocked: () => false, decideDataLimit: () => WITHIN, recordGatewayUsage: () => WITHIN })) {
  const phone = new PhoneSocket();
  const f = fixture({ id: "0123456789ab", owner: "user_owner1", auth: { secretHash: "x", host: "0123456789ab.example.test", created: 1 } }, phoneOnline ? [phone] : []);
  const object = new PhoneDO(f.ctx, { OWNER: { idFromName: (name: string) => name, get: getOwner } } as never);
  const sockets = () => f.ctx.getWebSockets(GATEWAY_REQUEST_TAG) as PhoneSocket[];
  return { f, object, phone, sockets };
}

function upgrade(requestId: string, account?: string): Request {
  const query = account === undefined ? "" : `&account=${account}`;
  return new Request(`https://phone/gateway?id=${requestId}${query}`, { headers: { Upgrade: "websocket" } });
}

const req = (requestId: string) => JSON.stringify({ t: "req", id: requestId, headers: {}, body: "{}" });
const head = (requestId: string) => JSON.stringify({ t: "head", id: requestId, status: 200, headers: { "content-type": "application/json" } });
const end = (requestId: string) => JSON.stringify({ t: "end", id: requestId });
const credit = (requestId: string, bytes: unknown = 4096) => JSON.stringify({ t: "credit", id: requestId, bytes });

test("the object hands the request to the phone and returns without waiting for the reply", async () => {
  const { f, object, phone, sockets } = setUp();
  const res = await object.fetch(upgrade(id));
  assert.equal(res.status, 101);
  const [request] = sockets();
  assert.deepEqual(request.tags, [GATEWAY_REQUEST_TAG, toRequestTag(id)]);
  await object.webSocketMessage(request as unknown as WebSocket, req(id));
  assert.deepEqual(phone.sent, [req(id)]);
  assert.deepEqual(f.alarms, []);
  assert.deepEqual(request.sent, []);

  await object.webSocketMessage(phone as unknown as WebSocket, head(id));
  await object.webSocketMessage(phone as unknown as WebSocket, end(id));
  assert.deepEqual(request.sent, [head(id), end(id)]);
});

test("a reply reaches only the socket of its own request", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  await object.fetch(upgrade(other));
  await object.webSocketMessage(phone as unknown as WebSocket, head(other));
  const [mine, theirs] = sockets();
  assert.deepEqual(mine.sent, []);
  assert.deepEqual(theirs.sent, [head(other)]);
});

test("a reply for a request that has gone is dropped", async () => {
  const { object, phone } = setUp();
  await object.webSocketMessage(phone as unknown as WebSocket, head(id));
  assert.deepEqual(phone.sent, []);
});

test("the agent going away before the end cancels the request on the phone, and only then", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  await object.fetch(upgrade(other));
  const [gone, finished] = sockets();
  await object.webSocketMessage(phone as unknown as WebSocket, end(other));
  await object.webSocketClose(gone as unknown as WebSocket);
  await object.webSocketClose(finished as unknown as WebSocket);
  await object.webSocketClose(gone as unknown as WebSocket);
  assert.deepEqual(phone.sent, [JSON.stringify({ t: "cancel", id })]);
});

test("a request's Close frame is answered, even before its end, and a lost request or a phone's Close frame is not", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  await object.fetch(upgrade(other));
  const [left, lost] = sockets();
  await object.webSocketClose(left as unknown as WebSocket, GatewayClose.Normal, "caller left", true);
  await object.webSocketClose(lost as unknown as WebSocket, 1006, "", false);
  await object.webSocketClose(phone as unknown as WebSocket, GatewayClose.Normal, "", true);
  assert.deepEqual([left.closed, lost.closed, phone.closed], [[[GatewayClose.Normal, "closed"]], [], []]);
  assert.deepEqual(phone.sent, [id, other].map((ended) => JSON.stringify({ t: "cancel", id: ended })));
});

test("a request to a phone that is offline is closed at once as never sent", async () => {
  const { object, sockets } = setUp(false);
  await object.fetch(upgrade(id));
  const [request] = sockets();
  await object.webSocketMessage(request as unknown as WebSocket, req(id));
  assert.deepEqual(request.closed, [[GatewayClose.NotSent, "offline"]]);
});

test("a request frame that names another request is not passed on", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  const [request] = sockets();
  await object.webSocketMessage(request as unknown as WebSocket, req(other));
  assert.deepEqual(phone.sent, []);
  assert.deepEqual(request.closed, [[GatewayClose.WrongRequest, "wrong request"]]);
});

test("the phone's socket closing closes every open request, and tells a sent one from one that was never sent", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  await object.fetch(upgrade(other));
  await object.webSocketMessage(sockets()[0] as unknown as WebSocket, req(id));
  await object.webSocketClose(phone as unknown as WebSocket);
  assert.deepEqual(sockets().map((s) => s.closed), [[[GatewayClose.PhoneOffline, "offline"]], [[GatewayClose.NotSent, "offline"]]]);
});

test("an unknown phone or a bad request id gets no socket", async () => {
  const f = fixture({});
  const object = new PhoneDO(f.ctx, {});
  assert.equal((await object.fetch(upgrade(id))).status, 404);
  const known = setUp();
  assert.equal((await known.object.fetch(upgrade("not-an-id"))).status, 400);
});

test("the object's gateway code keeps no timer and no alarm", () => {
  const text = readFileSync(new URL("../../src/gateway/gateway-sockets.ts", import.meta.url), "utf8");
  assert.doesNotMatch(text, /\bset(Timeout|Interval|Alarm)\b/);
  assert.doesNotMatch(text, /\bawait\b/);
});

test("a reply frame over the frame cap is dropped and recorded, not forwarded", async () => {
  const { object, phone, sockets } = setUp();
  const warnings: unknown[] = [];
  const originalWarn = console.warn;
  console.warn = (message: unknown) => { warnings.push(message); };
  try {
    await object.fetch(upgrade(id));
    const data = "x".repeat(GATEWAY_FRAME_MAX_BYTES);
    await object.webSocketMessage(phone as unknown as WebSocket, JSON.stringify({ t: "chunk", id, data }));
    const [request] = sockets();
    assert.deepEqual(request.sent, []);
    assert.deepEqual(warnings, ["Gateway frame too large"]);
  } finally {
    console.warn = originalWarn;
  }
});

test("a request frame over the frame cap is not passed to the phone", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  const [request] = sockets();
  const frame = JSON.stringify({ t: "req", id, method: "POST", path: "/mcp", headers: {}, body: "é".repeat(GATEWAY_FRAME_MAX_BYTES / 2) });
  await object.webSocketMessage(request as unknown as WebSocket, frame);
  assert.deepEqual(phone.sent, []);
  assert.deepEqual(request.closed, [[GatewayClose.FrameTooLarge, "too large"]]);
});

test("a request for another account, or to a phone no account owns, gets no socket", async () => {
  const { object, sockets } = setUp();
  assert.equal((await object.fetch(upgrade(id, "user_other"))).status, 403);
  assert.equal((await object.fetch(upgrade(id, "user_owner1"))).status, 101);
  const unowned = fixture({ id: "0123456789ab", auth: { secretHash: "x", host: "h", created: 1 } }, [new PhoneSocket()]);
  assert.equal((await new PhoneDO(unowned.ctx, {}).fetch(upgrade(other))).status, 403);
  assert.equal(sockets().length, 1);
});

test("a failed end is passed on to the agent's request as it came, billed as the frame it is, and ends the request", async () => {
  const billed: { bytes: number }[] = [];
  const owner = { isBlocked: () => false, decideDataLimit: () => WITHIN, recordGatewayUsage: (usage: (typeof billed)[number]) => { billed.push(usage); return WITHIN; } };
  const { sockets, phone, object } = setUp(true, () => owner);
  const failedEnd = JSON.stringify({ t: "end", id, failed: true });
  await object.fetch(upgrade(id, "user_owner1"));
  const [request] = sockets();
  await object.webSocketMessage(request as unknown as WebSocket, req(id));
  await object.webSocketMessage(phone as unknown as WebSocket, head(id));
  await object.webSocketMessage(phone as unknown as WebSocket, failedEnd);
  assert.deepEqual(request.sent, [head(id), failedEnd]);
  assert.equal((request.attachment as { isEnded: boolean }).isEnded, true);
  const crossed = [req(id), head(id), failedEnd].reduce((sum, frame) => sum + new TextEncoder().encode(frame).byteLength, 0);
  assert.equal(billed.reduce((sum, usage) => sum + usage.bytes, 0), crossed);
});

for (const [how, leave] of [
  ["is unlinked", (object: InstanceType<typeof PhoneDO>) => object.releaseOwner("user_owner1")],
  ["moves to another account", (object: InstanceType<typeof PhoneDO>) => object.linkOwner("user_other")],
] as const) {
  test(`a running request ends when the phone ${how}, and its bytes are billed to the account that ran it`, async () => {
    const billed: { account: string; bytes: number }[] = [];
    const getOwner = (account: string) => ({ isBlocked: () => false, decideDataLimit: () => WITHIN, findAccountEmail: () => null, recordGatewayUsage: ({ bytes }: { bytes: number }) => { billed.push({ account, bytes }); return WITHIN; } });
    const { sockets, phone, object } = setUp(true, getOwner);
    await object.fetch(upgrade(id, "user_owner1"));
    const [request] = sockets();
    await object.webSocketMessage(request as unknown as WebSocket, req(id));
    await leave(object);
    assert.deepEqual(request.closed, [[GatewayClose.PhoneOffline, "offline"]]);
    assert.ok(phone.sent.includes(JSON.stringify({ t: "cancel", id })));
    await object.webSocketMessage(phone as unknown as WebSocket, head(id));
    assert.deepEqual(request.sent, []);
    assert.deepEqual(billed, [{ account: "user_owner1", bytes: new TextEncoder().encode(req(id)).byteLength }]);
  });
}

test("a request is refused when the phone changes owner while the request is being admitted", async () => {
  const owner = { isBlocked: () => false, decideDataLimit: () => { f.rows.set("owner", "user_other"); return WITHIN; } };
  const { f, object } = setUp(true, () => owner);
  assert.equal((await object.fetch(upgrade(id))).status, 403);
  assert.deepEqual(f.ctx.getWebSockets(GATEWAY_REQUEST_TAG), []);
});

test("a file link's bytes are billed as the frames that crossed, and nothing of its path, name or token is stored or billed", async () => {
  const billed: { requests: number; bytes: number; durationMs: number }[] = [];
  const owner = { isBlocked: () => false, decideDataLimit: () => WITHIN, recordGatewayUsage: (usage: (typeof billed)[number]) => { billed.push(usage); return WITHIN; } };
  const { f, sockets, phone, object } = setUp(true, () => owner);
  const token = "secretLinkToken0123456789";
  const frames = {
    request: JSON.stringify({ t: "req", id, method: "GET", path: `/f/${token}/holiday-photo.jpg`, headers: {}, body: "" }),
    head: JSON.stringify({ t: "head", id, status: 200, headers: { "content-disposition": "attachment; filename=holiday-photo.jpg" } }),
    chunk: toWireData(buildBinaryFrame(BinaryKind.ReplyBody, id, Uint8Array.from([0, 1, 2, 3, 4, 5, 6, 7]))) as ArrayBuffer,
    end: end(id),
  };
  await object.fetch(upgrade(id, "user_owner1"));
  const [request] = sockets();
  await object.webSocketMessage(request as unknown as WebSocket, frames.request);
  for (const reply of [frames.head, frames.chunk, frames.end]) await object.webSocketMessage(phone as unknown as WebSocket, reply);
  assert.deepEqual(request.sent, [frames.head, frames.chunk, frames.end]);
  const crossed = Object.values(frames).reduce((sum, frame) => sum + (typeof frame === "string" ? new TextEncoder().encode(frame).byteLength : frame.byteLength), 0);
  assert.equal(billed.reduce((sum, usage) => sum + usage.bytes, 0), crossed);
  assert.ok(billed.every((usage) => Object.keys(usage).sort().join() === "bytes,durationMs,requests"));
  const everythingKept = JSON.stringify([f.trace, [...f.rows], billed]);
  for (const secret of [token, "holiday-photo", "/f/"]) assert.ok(!everythingKept.includes(secret), `${secret} was kept`);
  assert.deepEqual(f.trace.filter((entry) => Array.isArray(entry) && ["put", "delete"].includes(String(entry[0]))), []);
});

test("the object passes a credit from the Worker on to the phone, rebuilt from its id and byte count, and bills nothing for it", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  const [request] = sockets();
  await object.webSocketMessage(request as unknown as WebSocket, req(id));
  const billed = (request.attachment as { pendingBytes: number }).pendingBytes;
  await object.webSocketMessage(request as unknown as WebSocket, JSON.stringify({ t: "credit", id, bytes: 4096, extra: "x".repeat(100) }));
  await object.webSocketMessage(request as unknown as WebSocket, credit(id, REPLY_WINDOW_BYTES));
  assert.deepEqual(phone.sent, [req(id), credit(id, 4096), credit(id, REPLY_WINDOW_BYTES)]);
  assert.equal((request.attachment as { pendingBytes: number }).pendingBytes, billed);
  assert.deepEqual(request.closed, []);
});

test("a credit for another request, with no id, or with a byte count that is not a whole number from 1 to the window is not passed on and closes the request", async () => {
  const bad = [credit(other), JSON.stringify({ t: "credit", bytes: 1 }), credit(id, 0), credit(id, -1), credit(id, 1.5), credit(id, REPLY_WINDOW_BYTES + 1), credit(id, "4096"), credit(id, null), JSON.stringify({ t: "credit", id })];
  for (const frame of bad) {
    const { object, phone, sockets } = setUp();
    await object.fetch(upgrade(id));
    const [request] = sockets();
    await object.webSocketMessage(request as unknown as WebSocket, frame);
    assert.deepEqual(phone.sent, [], frame);
    assert.deepEqual(request.closed, [[GatewayClose.WrongRequest, "wrong request"]], frame);
  }
});

test("a credit for a request that has ended is not passed on, and the phone going offline closes a request that sends one", async () => {
  const { object, phone, sockets } = setUp();
  await object.fetch(upgrade(id));
  const [request] = sockets();
  await object.webSocketMessage(request as unknown as WebSocket, req(id));
  await object.webSocketMessage(phone as unknown as WebSocket, head(id));
  await object.webSocketMessage(phone as unknown as WebSocket, end(id));
  await object.webSocketMessage(request as unknown as WebSocket, credit(id));
  assert.deepEqual(phone.sent, [req(id)]);
  assert.deepEqual(request.closed, []);
  const offline = setUp(false);
  await offline.object.fetch(upgrade(id));
  const [offlineRequest] = offline.sockets();
  await offline.object.webSocketMessage(offlineRequest as unknown as WebSocket, credit(id));
  assert.deepEqual(offlineRequest.closed, [[GatewayClose.NotSent, "offline"]]);
});
