import { test } from "node:test";
import assert from "node:assert/strict";
import { registerHooks } from "node:module";

const hooks = registerHooks({
  resolve(specifier, context, next) {
    return specifier === "cloudflare:workers"
      ? { url: "data:text/javascript,export class DurableObject {}", shortCircuit: true }
      : next(specifier, context);
  },
});
const { default: worker } = await import("../../src/hosted/index.ts");
hooks.deregister();

const secret = "a".repeat(64);
const authorization = `Bearer 0123456789ab.${secret}`;

function control(known: boolean) {
  const calls: unknown[] = [];
  const stub = {
    deletePhone: async (s: string) => { calls.push(["deletePhone", s]); return known; },
  };
  const env = { ZONE: "example.test", CONTROL_LABEL: "api",
    PHONE: { idFromName: (name: string) => { calls.push(["id", name]); return name; }, get: () => stub } };
  return { calls, env };
}

test("DELETE /v1/phone answers 204, and 401 for a secret the phone doesn't hold", async () => {
  for (const known of [true, false]) {
    const { calls, env } = control(known);
    const res = await worker.fetch(new Request("https://api.example.test/v1/phone", { method: "DELETE", headers: { Authorization: authorization } }), env);
    assert.equal(res.status, known ? 204 : 401);
    assert.deepEqual(calls, [["id", "0123456789ab"], ["deletePhone", secret]]);
  }
  const { calls, env } = control(true);
  const res = await worker.fetch(new Request("https://api.example.test/v1/phone", { method: "DELETE" }), env);
  assert.equal(res.status, 401);
  assert.deepEqual(calls, []);
});

function watchedObjects(calls: unknown[]) {
  const watched = (name: string) => ({
    idFromName: (id: string) => { calls.push([name, "id", id]); return id; },
    get: () => { calls.push([name, "get"]); return new Proxy({}, { get: (_target, method) => { calls.push([name, String(method)]); return async () => null; } }); },
  });
  return { PHONE: watched("PHONE"), OWNER: watched("OWNER"), LINK_CODES: watched("LINK_CODES") };
}

async function withNoOutboundCalls(calls: unknown[], run: () => Promise<void>): Promise<void> {
  const original = globalThis.fetch;
  globalThis.fetch = (async (url: unknown) => { calls.push(["fetch", String(url)]); return new Response("synthetic failure", { status: 503 }); }) as typeof globalThis.fetch;
  try { await run(); } finally { globalThis.fetch = original; }
}

function buildControlEnv(calls: unknown[], extra: Record<string, unknown>): Record<string, unknown> {
  return { ZONE: "example.test", CONTROL_LABEL: "api", ...watchedObjects(calls), ...extra };
}

const GATEWAY_SETTINGS = [{}, { GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: "route-key" }];

test("POST /v1/enrol with no grant creates nothing", async () => {
  const bodies = [JSON.stringify({ code: "c" }), JSON.stringify({ kind: "gateway" }), JSON.stringify({ kind: "other" }), "{}", "not json", ""];
  for (const body of bodies) for (const settings of GATEWAY_SETTINGS) {
    const calls: unknown[] = [];
    await withNoOutboundCalls(calls, async () => {
      const req = new Request("https://api.example.test/v1/enrol", { method: "POST", body });
      const res = await worker.fetch(req, buildControlEnv(calls, settings) as never);
      const isGatewayConfigured = "GATEWAY_HOST" in settings;
      const isGatewayBody = body.includes('"kind":"gateway"');
      const expected = !isGatewayConfigured ? [404, "Not found"] : isGatewayBody ? [403, { error: "sign_in_again" }] : [400, { error: "bad_enrolment" }];
      assert.equal(res.status, expected[0], body);
      assert.deepEqual(isGatewayConfigured ? await res.json() : await res.text(), expected[1], body);
    });
    assert.deepEqual(calls, [], body);
  }
});

const ROUTE_KEY_ONLY = { GATEWAY_ROUTE_KEY: "route-key" };
const UNUSABLE_GATEWAY_HOSTS = [undefined, "", "not a host", "MCP.receptor.sh", "mcp.receptor.sh:443", "api.example.test", "example.test", "mcp.example.test", "0123456789ab.example.test"];
const USABLE_GATEWAY_HOST = "mcp.receptor.sh";
const GOOD_GATEWAY_ENROLMENT = JSON.stringify({ kind: "gateway", grant: `user_owner1.${"ab".repeat(32)}`, verifier: "A".repeat(43) });

async function postControl(path: string, headers: Record<string, string>, body: string | undefined, gatewayHost: string | undefined) {
  const calls: unknown[] = [];
  let res: Response | undefined;
  await withNoOutboundCalls(calls, async () => {
    const env = buildControlEnv(calls, { ...ROUTE_KEY_ONLY, GATEWAY_HOST: gatewayHost });
    res = await worker.fetch(new Request(`https://api.example.test${path}`, { method: "POST", headers, body }), env as never);
  });
  return { res: res!, calls };
}

test("with the route key set but no usable gateway host, a well-formed gateway enrolment answers 404 and reaches nothing", async () => {
  for (const host of UNUSABLE_GATEWAY_HOSTS) {
    const { res, calls } = await postControl("/v1/enrol", {}, GOOD_GATEWAY_ENROLMENT, host);
    assert.equal(res.status, 404, String(host));
    assert.equal(await res.text(), "Not found", String(host));
    assert.deepEqual(calls, [], String(host));
  }
  const { res, calls } = await postControl("/v1/enrol", {}, GOOD_GATEWAY_ENROLMENT, USABLE_GATEWAY_HOST);
  assert.equal(res.status, 403);
  assert.deepEqual(await res.json(), { error: "sign_in_again" });
  assert.deepEqual(calls, [["OWNER", "id", "user_owner1"], ["OWNER", "get"], ["OWNER", "takeEnrolGrant"]]);
});

test("with the route key set but no usable gateway host, a phone's link code request with a good bearer answers 404 and reaches nothing", async () => {
  for (const host of UNUSABLE_GATEWAY_HOSTS) {
    const { res, calls } = await postControl("/v1/phone/link-code", { Authorization: authorization }, undefined, host);
    assert.equal(res.status, 404, String(host));
    assert.equal(await res.text(), "Not found", String(host));
    assert.deepEqual(calls, [], String(host));
  }
  const { res, calls } = await postControl("/v1/phone/link-code", { Authorization: authorization }, undefined, USABLE_GATEWAY_HOST);
  assert.equal(res.status, 401);
  assert.deepEqual(calls, [["PHONE", "id", "0123456789ab"], ["PHONE", "get"], ["PHONE", "createLinkCode"]]);
});

test("a phone's own host answers 404 Not found like any unknown host, for every path and method, and reaches no object", async () => {
  const requests: [string, string, Record<string, string>][] = [
    ["GET", "/", {}], ["GET", "/mcp", {}], ["POST", "/mcp", { Authorization: authorization }], ["GET", "/authorize", {}], ["POST", "/token", {}],
    ["GET", "/.well-known/oauth-authorization-server", {}], ["PUT", "/u/file", {}], ["POST", "/u/file/name", { "Content-Length": String(200 * 1024 * 1024) }],
    ["GET", "/v1/phone", { Upgrade: "websocket", Authorization: authorization }], ["DELETE", "/v1/phone", { Authorization: authorization }],
  ];
  for (const settings of GATEWAY_SETTINGS) for (const host of ["0123456789ab.example.test", "0123456789AB.example.test:443"]) for (const [method, path, headers] of requests) {
    const calls: unknown[] = [];
    await withNoOutboundCalls(calls, async () => {
      const body = method === "GET" ? undefined : "{}";
      const res = await worker.fetch(new Request(`https://${host}${path}`, { method, body, headers }), buildControlEnv(calls, settings) as never);
      assert.equal(res.status, 404, `${method} ${host}${path}`);
      assert.equal(await res.text(), "Not found", `${method} ${host}${path}`);
    });
    assert.deepEqual(calls, [], `${method} ${host}${path}`);
  }
});

test("the phone's socket request reaches the phone named by its bearer, and a bearer that isn't one reaches no object", async () => {
  const seen: unknown[] = [];
  const stub = { fetch: async (req: Request) => { seen.push([req.headers.get("Upgrade"), req.headers.get("Authorization")]); return new Response("socket", { status: 200 }); } };
  const calls: unknown[] = [];
  const env = { ZONE: "example.test", CONTROL_LABEL: "api", PHONE: { idFromName: (name: string) => { calls.push(name); return name; }, get: () => stub } };
  const res = await worker.fetch(new Request("https://api.example.test/v1/phone", { headers: { Upgrade: "websocket", Authorization: authorization } }), env as never);
  assert.equal(await res.text(), "socket");
  assert.deepEqual(calls, ["0123456789ab"]);
  assert.deepEqual(seen, [["websocket", authorization]]);
  for (const bad of [undefined, "Bearer c", `Bearer 0123456789ab.${secret.slice(1)}`]) {
    calls.length = 0;
    const refused = await worker.fetch(new Request("https://api.example.test/v1/phone", { headers: bad === undefined ? { Upgrade: "websocket" } : { Upgrade: "websocket", Authorization: bad } }), env as never);
    assert.equal(refused.status, 401);
    assert.equal(await refused.text(), "Unknown phone");
    assert.deepEqual(calls, []);
  }
});
