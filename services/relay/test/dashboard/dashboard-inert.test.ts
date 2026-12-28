import { ApiPath } from "../../src/api/owner-api.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { ISSUER, JWKS_URL } from "../support/owner-jwt.ts";
import { ownerCookie, publishableKey, routeKey, untouchable, worker } from "../support/gateway-world.ts";

const HOSTS = ["api.example.test", "mcp.example.test", "mcp.gateway.test", "dashboard.gateway.test", "www.example.test"];
const PATHS = ["/", "/?x=1", "/activity", "/activity?limit=5", "/usage", "/signin?next=%2F", "/link", "/enrol", "/signout", "/delete-account", "/agents", "/agents/0123", "/phones/0123456789ab/activity", "/plan", "/settings", "/link-phone", "/api/overview", "/api/phone/activity", ApiPath.Pause];
const METHODS = ["GET", "POST", "HEAD"];
const UNCONFIGURED = [{ GATEWAY_ROUTE_KEY: undefined }, { GATEWAY_HOST: undefined }, { GATEWAY_HOST: "api.example.test" }, { GATEWAY_HOST: "mcp.example.test" }, { GATEWAY_HOST: "example.test" }];
const DASHBOARD_HOSTS = [{}, { DASHBOARD_HOST: "dashboard.gateway.test" }, { DASHBOARD_HOST: "mcp.gateway.test" }];

function buildEnv(flags: Record<string, unknown>, dashboard: Record<string, unknown>): Record<string, unknown> {
  return {
    ZONE: "example.test", CONTROL_LABEL: "api",
    GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: routeKey,
    CLERK_ISSUER: ISSUER, CLERK_JWKS_URL: JWKS_URL, CLERK_PUBLISHABLE_KEY: publishableKey,
    PHONE: untouchable("PHONE"), OWNER: untouchable("OWNER"), LINK_CODES: untouchable("LINK_CODES"),
    ...flags, ...dashboard,
  };
}

function expectedToday(host: string, path: string): [number, string] {
  return host === "api.example.test" && path.startsWith("/") && new URL(path, "https://x").pathname === "/" ? [200, "Receptor relay\n"] : [404, "Not found"];
}

test("with the gateway not configured, every dashboard path on every host answers exactly as an unknown path does", async () => {
  const cookie = await ownerCookie();
  for (const flags of UNCONFIGURED) {
    for (const dashboard of DASHBOARD_HOSTS) {
      const env = buildEnv(flags, dashboard);
      for (const host of HOSTS) {
        for (const path of PATHS) {
          for (const method of METHODS) {
            const where = `${method} ${host}${path} ${JSON.stringify({ ...flags, ...dashboard })}`;
            const res = await worker.fetch(new Request(`https://${host}${path}`, { method, headers: { Cookie: cookie } }), env as never);
            const [status, body] = expectedToday(host, path);
            assert.equal(res.status, status, where);
            assert.equal(await res.text(), body, where);
            assert.deepEqual([...res.headers.keys()], ["content-type"], where);
            assert.equal(res.headers.get("content-type"), "text/plain;charset=UTF-8", where);
          }
        }
      }
    }
  }
});
