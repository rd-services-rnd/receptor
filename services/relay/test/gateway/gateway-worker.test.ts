import { buildUnscopedTag } from "../support/forward-call.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { buildForwardedHeaders, forwardToOwnedPhone, relayReplyWithRefusal } from "../../src/gateway/gateway-forward.ts";
import { GATEWAY_FRAME_MAX_BYTES, GatewayClose, GatewayPurpose, parseGatewayReply } from "../../src/gateway/gateway-frame.ts";
import { RelayRefusalKind } from "../../src/phone/phone-status.ts";
import { createSetKey } from "../../src/sets/set-seal.ts";
import { worker } from "../support/gateway-world.ts";
import { FakeGatewaySocket } from "../support/fake-gateway-socket.ts";

const key = "test-route-key";
const phoneId = "0123456789ab";
const on = { ZONE: "example.test", GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: key };

async function routed(token: string, id = phoneId): Promise<string> {
  return `Bearer ${id}.${await buildUnscopedTag(id, key)}.${token}`;
}

const id = "0123456789abcdef0123456789abcdef";
const timings = { replyTimeoutMs: 60_000, keepAliveMs: 60_000 };

test("the MCP address opened in a browser says what it is for in a sentence, keeping the 405 and Allow that MCP clients read, and no phone is reached", async () => {
  let reached = false;
  const env = { ...on, CONTROL_LABEL: "api", PHONE: { idFromName: () => { reached = true; return ""; }, get: () => ({}) } };
  for (const method of ["GET", "DELETE"]) {
    const res = await worker.fetch(new Request("https://mcp.gateway.test/mcp", { method }), env);
    assert.equal(res.status, 405, method);
    assert.equal(res.headers.get("Allow"), "POST", method);
    assert.equal(res.headers.get("Content-Type"), "text/plain;charset=UTF-8", method);
    assert.equal(await res.text(), "This address is for your AI app, not a browser.\nTo connect the app to your phone, add this address to it.\n", method);
  }
  for (const path of ["/token", "/register"]) {
    const res = await worker.fetch(new Request(`https://mcp.gateway.test${path}`), env);
    assert.deepEqual([res.status, res.headers.get("Allow"), await res.text()], [405, "POST", "Use POST"], path);
  }
  assert.equal(reached, false);
});

test("only the allow-listed request headers travel, and the authorisation carries the phone's own token", () => {
  const headers = new Headers({ Authorization: "Bearer routed", Accept: "text/event-stream", Cookie: "c=1", "CF-Connecting-IP": "1.2.3.4", "Mcp-Method": "tools/call" });
  assert.deepEqual(buildForwardedHeaders(headers, "Bearer phone-token"), { authorization: "Bearer phone-token", accept: "text/event-stream", "mcp-method": "tools/call" });
});

test("reply frames are parsed at the boundary and keep only the allow-listed headers", () => {
  const head = parseGatewayReply(JSON.stringify({ t: "head", id, status: 200, headers: { "Content-Type": "application/json", "Set-Cookie": "x" } }));
  assert.deepEqual(head, { kind: "reply", frame: { t: "head", id, status: 200, headers: { "content-type": "application/json" } } });
  assert.deepEqual(parseGatewayReply(JSON.stringify({ t: "head", id, status: 101, headers: {} })), { kind: "not-gateway" });
  assert.deepEqual(parseGatewayReply(JSON.stringify({ t: "chunk", id: "short", data: "x" })), { kind: "not-gateway" });
  assert.deepEqual(parseGatewayReply(JSON.stringify({ t: "up" })), { kind: "not-gateway" });
  assert.deepEqual(parseGatewayReply("not json"), { kind: "not-gateway" });
});

test("a head, chunks and an end become one HTTP reply, and the socket is closed after", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  assert.deepEqual(ws.sent, ["frame"]);
  ws.frame({ t: "head", id, status: 200, headers: { "content-type": "application/json" } });
  const res = await pending;
  ws.frame({ t: "chunk", id, data: '{"a":' });
  ws.frame({ t: "chunk", id, data: "1}" });
  ws.frame({ t: "end", id });
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("content-type"), "application/json");
  assert.equal(await res.text(), '{"a":1}');
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "end"]]);
});

test("no head in time is a 504 from the request's own timer, and the socket is closed", async () => {
  const ws = new FakeGatewaySocket();
  const res = await relayReplyWithRefusal(ws, ["frame"], { replyTimeoutMs: 20, keepAliveMs: 60_000 }).then(reply => reply.res);
  assert.equal(res.status, 504);
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "timeout"]]);
});

test("the object closing the socket before a head is a 503 the agent can retry", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  ws.emit("close");
  const res = await pending;
  assert.equal(res.status, 503);
  assert.equal(res.headers.get("retry-after"), "5");
});

test("an event stream gets keep-alive lines from the Worker, only between whole events", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], { replyTimeoutMs: 60_000, keepAliveMs: 15 }).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: { "content-type": "text/event-stream" } });
  const res = await pending;
  ws.frame({ t: "chunk", id, data: "event: message\ndata: {\"half\":" });
  await new Promise((r) => setTimeout(r, 50));
  ws.frame({ t: "chunk", id, data: "1}\n\n" });
  await new Promise((r) => setTimeout(r, 50));
  ws.frame({ t: "end", id });
  const text = await res.text();
  assert.ok(text.startsWith('event: message\ndata: {"half":1}\n\n:\n\n'), JSON.stringify(text));
});

test("the agent going away cancels by closing the socket to the object", async () => {
  const ws = new FakeGatewaySocket();
  const pending = relayReplyWithRefusal(ws, ["frame"], timings).then(reply => reply.res);
  ws.frame({ t: "head", id, status: 200, headers: { "content-type": "text/event-stream" } });
  const res = await pending;
  await res.body!.cancel();
  assert.deepEqual(ws.closed, [[GatewayClose.Normal, "caller-left"]]);
});

test("a reply frame over the frame cap reaching the Worker is ignored", () => {
  const big = JSON.stringify({ t: "chunk", id, data: "x".repeat(GATEWAY_FRAME_MAX_BYTES) });
  assert.deepEqual(parseGatewayReply(big), { kind: "too-large" });
});

function tokenRequest(form: Record<string, string>): Request {
  return new Request("https://mcp.gateway.test/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded", Authorization: "Basic Y2xpZW50OnNlY3JldA==" },
    body: new URLSearchParams(form).toString(),
  });
}

test("an MCP request with no valid token is refused before its body is read", async () => {
  const env = { ...on, CONTROL_LABEL: "api", PHONE: { idFromName: () => "", get: () => ({}) } };
  const body = "x".repeat(4 * 1024 * 1024 + 1);
  const res = await worker.fetch(new Request("https://mcp.gateway.test/mcp", { method: "POST", headers: { Authorization: "Bearer junk" }, body }), env);
  assert.equal(res.status, 401);
});

for (const [purpose, method, path, text, retry] of [
  [GatewayPurpose.OwnerRead, "GET", "/health", "The dashboard asked this phone too often. Try again in a minute.\n", "60"],
  [GatewayPurpose.DeviceSet, "POST", "/mcp", "Daily limit reached. Try again in about an hour. More at receptor.sh/pricing\n", "3600"],
  [GatewayPurpose.FileLink, "GET", "/f/file", "This Receptor account has reached today's limit for file links. Try again in about an hour.\n", "4321"],
] as const) {
  test(`the ${purpose} limit keeps the phone's 429 response and reports the refusal`, async () => {
    const opened = new Response(text, { status: 429, headers: { "Retry-After": retry, "Cache-Control": "private" } });
    const env = { PHONE: { idFromName: String, get: () => ({ fetch: async () => opened }) } };
    const reply = await forwardToOwnedPhone(env as never, phoneId, "user_owner1", method, new URL(path, "https://mcp.gateway.test"), {}, "", purpose);
    assert.equal(reply.kind, "reply");
    assert.equal(reply.res.status, 429);
    assert.equal(reply.res.headers.get("Retry-After"), retry);
    assert.equal(await reply.res.text(), text);
    assert.equal(reply.refusal, RelayRefusalKind.OverLimit);
    assert.equal(reply.res.headers.get("Cache-Control"), "private");
    reply.res.headers.set("Cache-Control", "no-store");
    assert.equal(opened.headers.get("Cache-Control"), "private");
  });
}

test("a token that names a phone directly is refused without contacting it", async () => {
  const reached: string[] = [];
  const env = {
    ...on, CONTROL_LABEL: "api", DEVICE_SET_KEY: createSetKey(), AGENT_SET: {},
    PHONE: { idFromName: (name: string) => { reached.push(name); return name; }, get: () => ({}) },
  };
  const authorization = await routed("old");
  const response = await worker.fetch(new Request("https://mcp.gateway.test/mcp", {
    method: "POST", headers: { authorization }, body: "{}",
  }), env);
  assert.equal(response.status, 401);
  assert.deepEqual(await response.json(), { error: "invalid_token", error_description: "Reconnect" });
  assert.equal(response.headers.get("WWW-Authenticate"), 'Bearer error="invalid_token", resource_metadata="https://mcp.gateway.test/.well-known/oauth-protected-resource/mcp"');
  assert.equal(response.headers.get("Content-Type"), "application/json");
  for (const [grant_type, field] of [["authorization_code", "code"], ["refresh_token", "refresh_token"]]) {
    const reply = await worker.fetch(tokenRequest({ grant_type, [field]: authorization.slice(7) }), env);
    assert.equal(reply.status, 400);
    assert.equal(reply.headers.get("Content-Type"), "application/json");
    assert.equal(reply.headers.get("Cache-Control"), "no-store");
    assert.deepEqual(await reply.json(), { error: "invalid_grant", error_description: "Reconnect" });
  }
  assert.deepEqual(reached, []);
});
