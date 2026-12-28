import { test } from "node:test";
import assert from "node:assert/strict";
import { listRelaySources } from "../support/relay-sources.ts";
import { buildGatewayOrigin, isGatewayConfigured, parseGatewayTarget, type GatewayEnv } from "../../src/gateway/gateway-route.ts";
import { ApiPath } from "../../src/api/owner-api.ts";
import { buildWorld, ownerCookie, worker } from "../support/gateway-world.ts";

const ROUTE_KEY = "test-route-key";
const GATEWAY = "mcp.receptor.sh";
const DASHBOARD = "receptor.sh";
const NONE = { kind: "none" };
const HOSTS = ["mcp.example.test", "MCP.example.test:443", "dashboard.example.test", "api.example.test",
  "dash.example.test", "a.b.example.test", "example.test", GATEWAY, DASHBOARD];
const base: GatewayEnv = { ZONE: "example.test", CONTROL_LABEL: "api", GATEWAY_ROUTE_KEY: ROUTE_KEY };
const hosts: GatewayEnv = { ...base, GATEWAY_HOST: GATEWAY, DASHBOARD_HOST: DASHBOARD };

function served(site: string, host: string) {
  return { kind: "gateway", routeKey: ROUTE_KEY, site, origin: `https://${host}` };
}

test("with no gateway host or no route key, no host is served, whatever the dashboard host", () => {
  for (const gateway of [undefined, ""]) for (const dashboard of [undefined, "", DASHBOARD, GATEWAY, "dashboard.example.test"]) {
    const env = { ...base, GATEWAY_HOST: gateway, DASHBOARD_HOST: dashboard };
    assert.equal(isGatewayConfigured(env), false, `${gateway} ${dashboard}`);
    assert.throws(() => buildGatewayOrigin(env), /No gateway host/);
    for (const host of HOSTS) assert.deepEqual(parseGatewayTarget(host, env), NONE, `${gateway} ${dashboard} ${host}`);
  }
  for (const dashboard of [undefined, "", DASHBOARD, GATEWAY]) {
    const env = { ...base, GATEWAY_HOST: GATEWAY, DASHBOARD_HOST: dashboard, GATEWAY_ROUTE_KEY: undefined };
    assert.equal(isGatewayConfigured(env), false, String(dashboard));
    for (const host of HOSTS) assert.deepEqual(parseGatewayTarget(host, env), NONE, `${dashboard} ${host}`);
  }
});

test("set hosts on another zone, apex included, serve the gateway and the dashboard", () => {
  assert.equal(isGatewayConfigured(hosts), true);
  assert.equal(buildGatewayOrigin(hosts), `https://${GATEWAY}`);
  assert.deepEqual(parseGatewayTarget(GATEWAY, hosts), served("gateway", GATEWAY));
  assert.deepEqual(parseGatewayTarget(new URL("https://MCP.Receptor.SH:443").hostname, hosts), served("gateway", GATEWAY));
  assert.deepEqual(parseGatewayTarget(DASHBOARD, hosts), served("dashboard", DASHBOARD));
  for (const host of ["mcp.example.test", "api.example.test", "www.receptor.sh", "example.test"]) {
    assert.deepEqual(parseGatewayTarget(host, hosts), NONE, host);
  }
  assert.deepEqual(parseGatewayTarget(GATEWAY, { ...hosts, GATEWAY_HOST: undefined }), NONE);
  assert.deepEqual(parseGatewayTarget(DASHBOARD, { ...hosts, GATEWAY_ROUTE_KEY: undefined }), NONE);
});

test("the dashboard follows the gateway's host when no dashboard host is set, and an empty value counts as unset", () => {
  const gatewayOnly = { ...base, GATEWAY_HOST: GATEWAY };
  assert.equal(isGatewayConfigured(gatewayOnly), true);
  assert.deepEqual(parseGatewayTarget(GATEWAY, gatewayOnly), served("gateway-and-dashboard", GATEWAY));
  assert.deepEqual(parseGatewayTarget(GATEWAY, { ...gatewayOnly, DASHBOARD_HOST: "" }), served("gateway-and-dashboard", GATEWAY));
  for (const host of ["mcp.example.test", DASHBOARD]) assert.deepEqual(parseGatewayTarget(host, gatewayOnly), NONE, host);
  assert.deepEqual(parseGatewayTarget(GATEWAY, { ...hosts, DASHBOARD_HOST: GATEWAY }), served("gateway-and-dashboard", GATEWAY));
});

const ZONE_HOSTS = ["example.test", "mcp.example.test", "dashboard.example.test", "api.example.test", "ctl.example.test", "0123456789ab.example.test", "a.b.example.test"];
const OTHER_ZONE_HOSTS = ["notexample.test", "mcp.notexample.test", "example.test.other.test", "mcp.example.testing"];
const CONTROL_LABELS = ["api", "ctl", undefined];

test("a gateway host on the relay's zone, the apex and the control host included, means the gateway answers nothing", () => {
  for (const label of CONTROL_LABELS) for (const value of ZONE_HOSTS) {
    const env = { ...hosts, CONTROL_LABEL: label, GATEWAY_HOST: value };
    assert.equal(isGatewayConfigured(env), false, `${label} ${value}`);
    assert.throws(() => buildGatewayOrigin(env), /No gateway host/);
    for (const host of [...HOSTS, value]) assert.deepEqual(parseGatewayTarget(host, env), NONE, `${label} ${value} ${host}`);
  }
});

test("a dashboard host on the relay's zone serves no dashboard and leaves the gateway alone", () => {
  for (const label of CONTROL_LABELS) for (const value of ZONE_HOSTS) {
    const env = { ...hosts, CONTROL_LABEL: label, DASHBOARD_HOST: value };
    assert.deepEqual(parseGatewayTarget(GATEWAY, env), served("gateway", GATEWAY), `${label} ${value}`);
    for (const host of [...HOSTS, value]) assert.equal(isDashboardServed(host, env), false, `${label} ${value} ${host}`);
  }
});

test("a host on another zone is served even when its name ends like the relay's zone", () => {
  for (const label of CONTROL_LABELS) for (const value of [GATEWAY, ...OTHER_ZONE_HOSTS]) {
    const env = { ...base, CONTROL_LABEL: label, GATEWAY_HOST: value };
    assert.equal(isGatewayConfigured(env), true, `${label} ${value}`);
    assert.deepEqual(parseGatewayTarget(value, env), served("gateway-and-dashboard", value), `${label} ${value}`);
  }
  for (const label of CONTROL_LABELS) for (const value of OTHER_ZONE_HOSTS) {
    assert.deepEqual(parseGatewayTarget(value, { ...base, CONTROL_LABEL: label, GATEWAY_HOST: GATEWAY, DASHBOARD_HOST: value }), served("dashboard", value), `${label} ${value}`);
  }
});

function isDashboardServed(host: string, env: GatewayEnv): boolean {
  const target = parseGatewayTarget(host, env);
  return target.kind === "gateway" && target.site !== "gateway";
}

const UNUSABLE_HOSTS = ["MCP.receptor.sh", "mcp.receptor.sh.", " mcp.receptor.sh", "https://mcp.receptor.sh", "mcp.receptor.sh:443", "mcp.receptor.sh/mcp",
  "mcp..receptor.sh", "-mcp.receptor.sh", "mcp-.receptor.sh", "mcp_1.receptor.sh", "localhost", `${"x".repeat(64)}.receptor.sh`, `${"a.".repeat(127)}sh`,
  "api.example.test", "API.example.test"];

test("an unusable gateway host, or the control host, means the gateway answers nothing", () => {
  for (const value of UNUSABLE_HOSTS) {
    const env = { ...hosts, GATEWAY_HOST: value };
    assert.equal(isGatewayConfigured(env), false, value);
    for (const host of [...HOSTS, value]) assert.deepEqual(parseGatewayTarget(host, env), { kind: "none" }, `${value} ${host}`);
  }
});

test("an unusable dashboard host, or the control host, serves no dashboard and leaves the gateway alone", () => {
  for (const value of UNUSABLE_HOSTS) {
    const env = { ...hosts, DASHBOARD_HOST: value };
    assert.deepEqual(parseGatewayTarget(GATEWAY, env), served("gateway", GATEWAY), value);
    for (const host of [...HOSTS, value]) assert.equal(isDashboardServed(host, env), false, `${value} ${host}`);
  }
});

function sessionFor(host: string): Promise<string> {
  return ownerCookie("user_owner1", { origin: `https://${host}` });
}

function get(env: Record<string, unknown>, url: string, cookie?: string): Promise<Response> {
  return worker.fetch(new Request(url, { headers: cookie ? { Cookie: cookie } : {} }), env as never);
}

test("with separate hosts the dashboard's host serves the dashboard", async () => {
  const { env } = await buildWorld();
  Object.assign(env, { GATEWAY_HOST: GATEWAY, DASHBOARD_HOST: DASHBOARD });
  const dashboard = await get(env, `https://${DASHBOARD}/`, await sessionFor(DASHBOARD));
  assert.equal(dashboard.status, 200);
  assert.equal((await get(env, `https://${DASHBOARD}/signin?next=%2F`)).status, 200);
  assert.equal((await get(env, "https://mcp.example.test/.well-known/oauth-authorization-server")).status, 404);
  assert.equal(await (await get(env, "https://api.example.test/")).text(), "Receptor relay\n");
});

test("on set hosts, an owner session counts only on the host it was made for", async () => {
  const { env } = await buildWorld();
  Object.assign(env, { GATEWAY_HOST: GATEWAY, DASHBOARD_HOST: DASHBOARD });
  assert.equal((await get(env, `https://${DASHBOARD}/`, await sessionFor(GATEWAY))).status, 302);
  assert.equal((await get(env, `https://${DASHBOARD}/`, await sessionFor("mcp.example.test"))).status, 302);
  assert.equal((await get(env, `https://${GATEWAY}/link`, await sessionFor(DASHBOARD))).status, 302);
  assert.equal((await get(env, `https://${GATEWAY}/link`, await sessionFor(GATEWAY))).status, 200);
  assert.equal((await get(env, `https://${GATEWAY}${ApiPath.Overview}`, await sessionFor(GATEWAY))).status, 200);
});

test("on set hosts, linking a phone takes the form only from the set gateway host", async () => {
  const { env } = await buildWorld();
  Object.assign(env, { GATEWAY_HOST: GATEWAY, DASHBOARD_HOST: DASHBOARD });
  const post = async (origin: string) => worker.fetch(new Request(`https://${GATEWAY}/link`, {
    method: "POST",
    headers: { Cookie: await sessionFor(GATEWAY), Origin: origin, "Content-Type": "application/x-www-form-urlencoded" },
    body: "code=ABCD-EFGH",
  }), env as never);
  assert.equal((await post("https://mcp.example.test")).status, 403);
  assert.equal((await post(`https://${DASHBOARD}`)).status, 403);
  assert.equal((await post(`https://${GATEWAY}`)).status, 400);
});

test("no relay source names a set host", () => {
  for (const [name, source] of listRelaySources()) {
    assert.equal(source.includes(GATEWAY) || source.includes(DASHBOARD), false, name);
  }
});
