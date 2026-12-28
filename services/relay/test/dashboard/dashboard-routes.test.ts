import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { listRelaySources } from "../support/relay-sources.ts";
import { ApiPath } from "../../src/api/owner-api.ts";
import { parseGatewayTarget } from "../../src/gateway/gateway-route.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { SHELL_MARKUP } from "../support/fake-assets.ts";
import { buildWorld, linkOwnerPhone, ownerCookie, phoneId, routeKey, worker } from "../support/gateway-world.ts";

const DASHBOARD_ORIGIN = "https://dashboard.gateway.test";
const activityPage = JSON.stringify({ entries: [{ type: "time", seq: 9, ts: 9000, action: "private.activity.marker" }], more: false });

function dashboardCookie(sub = "user_owner1"): Promise<string> {
  return ownerCookie(sub, { origin: DASHBOARD_ORIGIN });
}

function get(env: Record<string, unknown>, url: string, cookie?: string): Promise<Response> {
  return worker.fetch(new Request(url, { headers: cookie ? { Cookie: cookie } : {} }), env as never);
}

test("a signed-out owner opening the dashboard is sent to sign in and comes back to it, reaching no phone", async () => {
  const { env, reached } = await buildWorld();
  const res = await get(env, `${GATEWAY_ORIGIN}/`);
  assert.equal(res.status, 302);
  assert.equal(res.headers.get("location"), "/signin?next=%2F");
  assert.equal(res.headers.get("cache-control"), "no-store");
  const forged = await get(env, `${GATEWAY_ORIGIN}/`, await ownerCookie("user_owner1", { signingKey: "another-key" }));
  assert.equal(forged.status, 302);
  const signIn = await get(env, `${GATEWAY_ORIGIN}/signin?next=%2F`);
  assert.equal(signIn.status, 200);
  assert.match(await signIn.text(), /<form id="sign-in-form" method="post" action="\/signin" hidden><input type="hidden" name="next" value="\/">/);
  assert.deepEqual(reached, []);
});

test("a signed-in owner gets the dashboard page with a strict policy, no Clerk and no Activity in it", async () => {
  const { env, reached } = await buildWorld(undefined, activityPage);
  await linkOwnerPhone(env);
  reached.length = 0;
  const res = await get(env, `${GATEWAY_ORIGIN}/`, await ownerCookie());
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("content-type"), "text/html; charset=utf-8");
  assert.equal(res.headers.get("cache-control"), "no-store");
  assert.equal(res.headers.get("referrer-policy"), "same-origin");
  assert.equal(res.headers.get("x-content-type-options"), "nosniff");
  assert.equal(res.headers.get("content-security-policy"), [
    "default-src 'none'",
    "script-src 'self'",
    "style-src 'self'",
    "connect-src 'self'",
    "img-src 'self' data:",
    "form-action 'self'",
    "frame-ancestors 'none'",
    "base-uri 'none'",
  ].join("; "));
  assert.equal(await res.text(), SHELL_MARKUP);
  assert.deepEqual(reached, []);
});

test("every dashboard page opens at its own address, and a signed-out owner comes back to the one they asked for", async () => {
  const { env } = await buildWorld();
  for (const path of ["/agents", "/agents/k3f9q2", "/phones/0123456789ab", "/phones/0123456789ab/activity", "/plan", "/settings", "/link-phone"]) {
    const page = await get(env, GATEWAY_ORIGIN + path, await ownerCookie());
    assert.deepEqual([page.status, await page.text()], [200, SHELL_MARKUP], path);
    const signedOut = await get(env, GATEWAY_ORIGIN + path);
    assert.deepEqual([signedOut.status, signedOut.headers.get("location")], [302, `/signin?next=${encodeURIComponent(path)}`], path);
  }
});

test("an address that isn't a page answers 404, inside the dashboard for a signed-in owner's browser", async () => {
  const { env } = await buildWorld();
  const open = async (path: string, headers: Record<string, string>) => worker.fetch(new Request(GATEWAY_ORIGIN + path, { headers }), env as never);
  const cookie = await ownerCookie();
  for (const path of ["/index.html", "/dashboard", "/dashboard.html", "//", "/activity/", "/agents/a/b", "/phones", "/_headers"]) {
    const program = await open(path, { Cookie: cookie });
    assert.deepEqual([program.status, await program.text()], [404, "Not found"], path);
    const browser = await open(path, { Cookie: cookie, Accept: "text/html" });
    assert.deepEqual([browser.status, await browser.text()], [404, SHELL_MARKUP], path);
    const signedOut = await open(path, { Accept: "text/html" });
    assert.equal(signedOut.status, 404, path);
    assert.match(await signedOut.text(), /<h1>Page not found<\/h1>/, path);
  }
});

test("another owner's session reads nothing of a phone it isn't linked to", async () => {
  const { env, phone } = await buildWorld(undefined, activityPage);
  await linkOwnerPhone(env);
  const other = await get(env, `${GATEWAY_ORIGIN}${ApiPath.PhoneActivity}?phone=${phoneId}`, await ownerCookie("user_other"));
  assert.equal(other.status, 404);
  assert.deepEqual(await other.json(), { error: "unknown_phone" });
  assert.deepEqual(phone.frames, []);
});

test("the dashboard host comes from config and is the gateway's host by default", () => {
  const on = { ZONE: "example.test", CONTROL_LABEL: "api", GATEWAY_HOST: "mcp.gateway.test", GATEWAY_ROUTE_KEY: routeKey };
  assert.deepEqual(parseGatewayTarget("mcp.gateway.test", on), { kind: "gateway", routeKey, site: "gateway-and-dashboard", origin: GATEWAY_ORIGIN });
  const own = { ...on, DASHBOARD_HOST: "dashboard.gateway.test" };
  assert.deepEqual(parseGatewayTarget("mcp.gateway.test", own), { kind: "gateway", routeKey, site: "gateway", origin: GATEWAY_ORIGIN });
  assert.deepEqual(parseGatewayTarget("dashboard.gateway.test", own), { kind: "gateway", routeKey, site: "dashboard", origin: DASHBOARD_ORIGIN });
  assert.deepEqual(parseGatewayTarget(new URL("https://DASHBOARD.gateway.test:443").hostname, own), { kind: "gateway", routeKey, site: "dashboard", origin: DASHBOARD_ORIGIN });
  assert.deepEqual(parseGatewayTarget("dashboard.gateway.test", { ...own, GATEWAY_ROUTE_KEY: undefined }), { kind: "none" });
  for (const dashboardHost of ["api.example.test", "Dash_board.example.test", "a..example.test", "-dash.example.test", "dash-.example.test", "dashboard", " ", `${"x".repeat(64)}.example.test`]) {
    assert.deepEqual(parseGatewayTarget("mcp.gateway.test", { ...on, DASHBOARD_HOST: dashboardHost }), { kind: "gateway", routeKey, site: "gateway", origin: GATEWAY_ORIGIN }, dashboardHost);
    assert.deepEqual(parseGatewayTarget(dashboardHost, { ...on, DASHBOARD_HOST: dashboardHost }), { kind: "none" }, dashboardHost);
  }
});

test("on its own host the dashboard needs a session made for that host and serves only owner pages", async () => {
  const { env, phone, sockets } = await buildWorld(undefined, activityPage);
  env.DASHBOARD_HOST = "dashboard.gateway.test";
  await linkOwnerPhone(env);
  assert.equal((await get(env, `${DASHBOARD_ORIGIN}/`, await ownerCookie())).status, 302);
  assert.equal((await get(env, `${DASHBOARD_ORIGIN}${ApiPath.Overview}`, await ownerCookie())).status, 401);
  assert.equal((await get(env, `${DASHBOARD_ORIGIN}/`, await dashboardCookie())).status, 200);
  assert.equal((await get(env, DASHBOARD_ORIGIN + ApiPath.Overview, await dashboardCookie())).status, 200);
  sockets.push({ readyState: WebSocket.OPEN });
  const activity = await get(env, `${DASHBOARD_ORIGIN}${ApiPath.PhoneActivity}?phone=${phoneId}`, await dashboardCookie());
  assert.equal(activity.status, 200);
  assert.deepEqual(phone.frames.map((f) => f.path), ["/activity?limit=50"]);
  const signIn = await get(env, `${DASHBOARD_ORIGIN}/signin?next=%2F`);
  assert.equal(signIn.status, 200);
  assert.equal((await get(env, `${DASHBOARD_ORIGIN}/signin?next=${encodeURIComponent("/link")}`)).status, 400);
  for (const path of ["/link", "/authorize", "/authorize/wait", "/.well-known/oauth-authorization-server", "/clients/x"]) {
    assert.equal((await get(env, `${DASHBOARD_ORIGIN}${path}`, await dashboardCookie())).status, 404, path);
  }
  for (const path of ["/mcp", "/token", "/register", "/link"]) {
    const res = await worker.fetch(new Request(`${DASHBOARD_ORIGIN}${path}`, { method: "POST", body: "{}" }), env as never);
    assert.equal(res.status, 404, path);
  }
  assert.equal((await get(env, `${GATEWAY_ORIGIN}/`, await ownerCookie())).status, 404);
  assert.equal((await get(env, `${GATEWAY_ORIGIN}/signin?next=%2F`)).status, 400);
  assert.equal((await get(env, GATEWAY_ORIGIN + ApiPath.Overview, await ownerCookie())).status, 200);
});

test("the address the phone app opens leads to Agents on the dashboard's own host", async () => {
  for (const [host, origin] of [[undefined, GATEWAY_ORIGIN], ["dashboard.gateway.test", DASHBOARD_ORIGIN]] as const) {
    const { env } = await buildWorld();
    env.DASHBOARD_HOST = host;
    const res = await get(env, `${GATEWAY_ORIGIN}/devices`);
    assert.deepEqual([res.status, res.headers.get("location"), res.headers.get("cache-control")], [302, `${origin}/agents`, "no-store"]);
  }
});

test("no relay source names the deployed domain", () => {
  const zone = /^ZONE = "([^"]+)"/m.exec(readFileSync(new URL("../../wrangler.production.toml", import.meta.url), "utf8"))![1];
  for (const [name, source] of listRelaySources()) {
    assert.equal(source.includes(zone), false, name);
  }
});
