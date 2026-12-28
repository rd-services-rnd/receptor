import { test } from "node:test";
import assert from "node:assert/strict";
import { buildWorld, routeKey, selfHosted } from "../support/gateway-world.ts";

const host = "relay.owner.workers.dev";
const origin = "https://" + host;
const settings = { PUBLIC_HOST: host, GATEWAY_ROUTE_KEY: routeKey };

function get(url: string, env = settings) {
  return selfHosted.fetch(new Request(url, { headers: { "X-Forwarded-Host": "wrong.example" } }), env as never);
}

test("one workers.dev name serves control, gateway and dashboard without a zone", async () => {
  const discovery = await get(origin + "/.well-known/oauth-authorization-server");
  assert.equal((await discovery.json()).issuer, origin);
  assert.equal((await get(origin + "/v1/version")).status, 200);
  assert.equal((await get(origin + "/v1/phone")).status, 401);
  const { env } = await buildWorld();
  const dashboard = await get(origin, { ...env, ...settings, OWNER_AUTH: "clerk" });
  assert.equal(dashboard.headers.get("Location"), "/signin?next=%2F");
});

test("one host never falls back to separate hosts, other ports, plain HTTP or an invalid public host", async () => {
  const { env } = await buildWorld();
  const combined = { ...env, ...settings, DASHBOARD_HOST: "other.example" };
  for (const base of ["https://api.example.test", "https://mcp.gateway.test", "https://other.example", origin + ":8443", "http://" + host, origin + ".example"]) {
    for (const path of ["/v1/version", "/.well-known/oauth-authorization-server", "/"]) assert.equal((await get(base + path, combined)).status, 404);
  }
  for (const PUBLIC_HOST of ["", origin, "host/path", "*.example", host + ":443"]) {
    assert.equal((await get(origin + "/v1/version", { ...combined, PUBLIC_HOST })).status, 404);
  }
});
