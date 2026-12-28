import { test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { fakeAssets } from "../support/fake-assets.ts";
import { buildWorld, namespace, phoneId, routeKey, selfHosted, SelfHostedOwner } from "../support/gateway-world.ts";
import { ApiPath } from "../../src/api/owner-api.ts";
import { makeNarrowTestKeys } from "../support/narrow-keys.ts";
import { buildPkceChallenge, sha256Hex } from "../../src/shared/logic.ts";
import { findOwnerSession, parseOwnerAuth } from "../../src/owner/owner-auth.ts";
import { createSetKey } from "../../src/sets/set-seal.ts";

const host = "relay.owner.workers.dev";
const origin = "https://" + host;
const key = randomBytes(32).toString("hex");
const hash = await sha256Hex(key);
const OWNER = namespace(() => new SelfHostedOwner(fixture({}).ctx, {} as never));
const settings = { PUBLIC_HOST: host, GATEWAY_ROUTE_KEY: routeKey, OWNER_KEY_HASH: hash, OWNER, ASSETS: fakeAssets };
const single = { ...settings, OWNER_AUTH: "none", SETUP_KEY_HASH: hash };
const signIn = "/signin?next=%2F";
const form = (value = key, from = origin) => ({ method: "POST", headers: { Origin: from }, body: new URLSearchParams({ key: value }) });

function ask(env: object, path: string, init?: RequestInit) {
  return selfHosted.fetch(new Request(origin + path, init), env as never);
}

test("the owner key only works in a same-origin form and the resulting cookie expires and binds to this relay", async () => {
  const formPage = await ask(settings, signIn);
  assert.equal(formPage.headers.get("Referrer-Policy"), "same-origin");
  for (const request of [form("wrong"), form(key, "https://other.example"), form(hash)]) {
    const res = await ask(settings, signIn, request);
    assert.equal(res.status, 403);
    assert.equal(res.headers.has("Set-Cookie"), false);
  }
  assert.equal((await ask(settings, signIn + "&key=" + key)).headers.has("Set-Cookie"), false);
  assert.equal((await ask(settings, "/signin?next=//other.example", form())).status, 400);
  const res = await ask(settings, signIn, form());
  assert.equal(res.status, 303);
  assert.equal(res.headers.get("Location"), "/");
  const [set] = res.headers.getSetCookie();
  assert.match(set, /^__Host-receptor=.*; Path=\/; Max-Age=43200; Secure; HttpOnly; SameSite=Lax$/);
  const cookie = set.split(";")[0];
  assert.ok(!cookie.includes(key) && !cookie.includes(hash));
  const headers = { cookie };
  const dashboard = await ask(settings, "/", { headers });
  assert.equal(dashboard.status, 200);
  assert.doesNotMatch(await dashboard.text(), /clerk\.com|clerk-js|pk_live/);
  const auth = parseOwnerAuth(settings as never);
  assert.ok(auth?.kind === "key");
  const req = new Request(origin, { headers });
  assert.equal((await findOwnerSession(req, origin, auth, settings as never))?.accountId, "key");
  assert.equal(await findOwnerSession(req, "https://other.example", auth, settings as never), null);
  assert.equal((await ask(settings, "/", { headers: { cookie: cookie + "0" } })).status, 302);
  assert.equal((await ask({ ...settings, OWNER_KEY_HASH: await sha256Hex("rotated") }, "/", { headers })).status, 302);
  assert.equal((await ask(settings, "/signout", form(key, "https://other.example"))).status, 403);
  assert.match((await ask(settings, "/signout", { method: "POST", headers: { origin } })).headers.get("Set-Cookie")!, /Max-Age=0/);
});

test("without owner sign-in the relay refuses dashboard controls and anonymous MCP, even with a previous owner cookie", async () => {
  const cookie = (await ask(settings, signIn, form())).headers.get("Set-Cookie")!;
  for (const path of ["/", "/agents", "/devices", "/link", "/delete-account", ApiPath.Overview, ApiPath.PhoneConnections, ApiPath.Pause, ApiPath.ClearPhone, "/v1/phone/link-code"]) {
    const method = [ApiPath.Pause, ApiPath.ClearPhone, "/v1/phone/link-code"].includes(path) ? "POST" : "GET";
    const res = await ask(single, path, { method, headers: { cookie, origin, "Content-Type": "application/json", authorization: "Bearer " + phoneId + "." + key } });
    assert.equal(res.status, 404, path);
  }
  assert.equal((await ask(single, "/signin")).status, 400);
  assert.equal((await ask(single, signIn, form())).headers.has("Set-Cookie"), false);
  for (const authorization of ["", "Bearer " + key]) assert.equal((await ask(single, "/mcp", { method: "POST", headers: { authorization } })).status, 401);
  for (const OWNER_AUTH of ["invalid", "oidc", "clerk"]) assert.equal((await ask({ ...settings, OWNER_AUTH }, "/")).status, 503);
  assert.equal((await ask({ ...single, SETUP_KEY_HASH: undefined }, "/enrol")).status, 503);
});

test("a setup key still needs a signed one-use grant and verifier, and a second phone can attach", async () => {
  const env = { ...single, RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText } as Record<string, unknown>;
  const owner = new SelfHostedOwner(fixture({}).ctx, env as never);
  env.OWNER = namespace(() => owner);
  env.PHONE = namespace(() => new PhoneDO(fixture({}).ctx, env as never));
  const verifier = randomBytes(32).toString("base64url");
  const path = "/enrol?challenge=" + await buildPkceChallenge(verifier);
  assert.equal((await ask(env, path, form("wrong"))).status, 403);
  assert.equal((await ask(env, path, form(key, "https://other.example"))).status, 403);
  assert.doesNotMatch(await (await ask(env, path)).text(), /enrolGrant/);
  const page = await ask(env, path, form());
  assert.equal(page.headers.has("Set-Cookie"), false);
  const href = /href="(app\.receptor\.broker:\/\/enrol\?[^"]+)"/.exec(await page.text())![1];
  const grant = new URL(href.replaceAll("&amp;", "&")).searchParams.get("enrolGrant");
  const enrol = (value: string) => ask(env, "/v1/enrol", { method: "POST", body: JSON.stringify({ kind: "gateway", grant, verifier: value }) });
  assert.equal((await enrol(randomBytes(32).toString("base64url"))).status, 403);
  const reply = await (await enrol(verifier)).json();
  assert.equal(reply.host, host);
  assert.equal(reply.socket, "wss://" + host + "/v1/phone");
  assert.equal(reply.url, origin + "/mcp");
  assert.equal((await enrol(verifier)).status, 403);
  assert.equal((await ask(env, path, form())).status, 200);
  assert.equal(owner.addPhoneInPlaceOf(phoneId, null).kind, "added");
  assert.deepEqual(owner.listPhones(), [reply.id, phoneId]);
});

for (const mode of ["key", "none"]) test(mode + " checks the key before showing the phone checklist", async () => {
  const { env, phoneRows, phone } = await buildWorld();
  Object.assign(env, mode === "none" ? single : settings, { OWNER_AUTH: mode, DEVICE_SET_KEY: createSetKey(), AGENT_SET: {} });
  env.OWNER.get(mode).addPhoneInPlaceOf(phoneId, null);
  phoneRows.rows.set("owner", mode);
  const path = "/authorize?" + new URLSearchParams({ client_id: "client", redirect_uri: "https://client.example/cb",
    code_challenge_method: "S256", response_type: "code", code_challenge: "a".repeat(43) });
  const redirect = await ask(env, path);
  assert.equal(redirect.status, 302);
  const login = redirect.headers.get("location")!;
  assert.equal((await ask(env, login, form("bad"))).status, 403);
  const reply = await ask(env, login, form());
  assert.equal(reply.status, 303);
  assert.match(reply.headers.getSetCookie()[0], mode === "none" ? /; Max-Age=900;/ : /; Max-Age=43200;/);
  const headers = { cookie: reply.headers.get("set-cookie")!.split(";")[0] };
  assert.match(await (await ask(env, path, { headers })).text(), /type="checkbox"/);
  if (mode === "none") {
    const shortcut = await ask(env, "/devices", { headers });
    assert.equal(shortcut.status, 404);
    assert.match(await shortcut.text(), /Choose phones when you connect your agent/);
  }
  assert.equal(phone.frames.length, 0);
});
