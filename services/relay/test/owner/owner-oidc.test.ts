import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { createSetKey } from "../../src/sets/set-seal.ts";
import { buildWorld, phoneId, routeKey, selfHosted } from "../support/gateway-world.ts";
import { ISSUER, PUBLIC_JWK, JWKS_URL, signOwnerToken } from "../support/owner-jwt.ts";
import { parseOwnerAuth, findOwnerSession } from "../../src/owner/owner-auth.ts";
import { permitsOidcAccount } from "../../src/owner/owner-oidc.ts";

const host = "relay.example";
const origin = "https://" + host;
const { env, phoneRows } = await buildWorld();
const settings = { OWNER: env.OWNER, PUBLIC_HOST: host, OWNER_AUTH: "oidc", OIDC_ISSUER: ISSUER, OIDC_CLIENT_ID: "app",
  OIDC_SUBJECTS: JSON.stringify(["owner"]), GATEWAY_ROUTE_KEY: routeKey };
const ask = (path: string, cookie = "") => selfHosted.fetch(new Request(origin + path, { headers: { cookie } }), settings as never);
const cookieOf = (r: Response) => r.headers.get("set-cookie")!.split(";")[0];
const next = "/enrol?challenge=" + "a".repeat(43);
const start = "/signin?next=" + encodeURIComponent(next);

test("OIDC requires exact subjects and HTTPS on a private deployment", () => {
  for (const OIDC_SUBJECTS of [undefined, "", "[]", '["*"]', '[""]', '["owner",null]']) {
    assert.equal(parseOwnerAuth({ ...settings, OIDC_SUBJECTS } as never), null);
  }
  for (const OIDC_ISSUER of ["http://issuer.example", "https://user@issuer.example", "bad"]) {
    assert.equal(parseOwnerAuth({ ...settings, OIDC_ISSUER } as never), null);
  }
  assert.equal(parseOwnerAuth({ ...settings, PUBLIC_HOST: undefined } as never), null);
});

test("the Worker binds the browser, verifier, nonce and subject to the signed provider response", async t => {
  const original = globalThis.fetch;
  t.after(() => { globalThis.fetch = original; });
  let authorize: URLSearchParams;
  let claims: Record<string, unknown> = {};
  let wrongKey = false;
  let exchanges = 0;
  globalThis.fetch = async (input, init) => {
    const url = String(input);
    if (url === ISSUER + "/.well-known/openid-configuration") return Response.json({ issuer: ISSUER,
      authorization_endpoint: ISSUER + "/auth", token_endpoint: ISSUER + "/token", jwks_uri: JWKS_URL });
    if (url === JWKS_URL) return Response.json({ keys: [PUBLIC_JWK] });
    assert.equal(url, ISSUER + "/token");
    const body = new URLSearchParams(String(init?.body));
    exchanges++;
    assert.equal(body.get("redirect_uri"), origin + "/signin");
    assert.equal(createHash("sha256").update(body.get("code_verifier")!).digest("base64url"), authorize.get("code_challenge"));
    const token = await signOwnerToken("owner", { claims: { aud: "app", azp: "app", nonce: authorize.get("nonce"), ...claims }, signWithOtherKey: wrongKey });
    return Response.json({ access_token: "synthetic", token_type: "Bearer", id_token: token });
  };
  assert.equal((await ask("/signin?next=//elsewhere.example")).status, 400);
  const redirect = await ask(start);
  assert.equal(redirect.status, 302);
  authorize = new URL(redirect.headers.get("location")!).searchParams;
  assert.equal(authorize.get("code_challenge_method"), "S256");
  assert.equal(authorize.get("redirect_uri"), origin + "/signin");
  const attempt = cookieOf(redirect);
  const callback = "/signin?code=test&state=" + authorize.get("state");
  for (const cookie of ["", attempt + "a", cookieOf(await ask(start))]) assert.equal((await ask(callback, cookie)).status, 403);
  assert.equal(exchanges, 0);
  const success = await ask(callback, attempt);
  assert.equal(success.status, 303);
  assert.equal(success.headers.get("location"), next);
  const request = new Request(origin, { headers: { cookie: cookieOf(success) } });
  const auth = parseOwnerAuth(settings as never)!;
  assert.ok(auth.kind === "oidc");
  const session = await findOwnerSession(request, origin, auth, settings as never);
  assert.ok(session);
  assert.ok(await permitsOidcAccount(auth.config, session.accountId));
  Object.assign(env, settings, { DEVICE_SET_KEY: createSetKey(), AGENT_SET: {} });
  env.OWNER.get(session.accountId).addPhoneInPlaceOf(phoneId, null);
  phoneRows.rows.set("owner", session.accountId);
  const query = new URLSearchParams({ client_id: "client", redirect_uri: "https://client.example/cb",
    code_challenge_method: "S256", response_type: "code", code_challenge: "a".repeat(43) });
  const picker = await selfHosted.fetch(new Request(origin + "/authorize?" + query, { headers: request.headers }), env as never);
  assert.match(await picker.text(), /type="checkbox"/);
  const removed = parseOwnerAuth({ ...settings, OIDC_SUBJECTS: '["someone-else"]' } as never)!;
  assert.ok(removed.kind === "oidc");
  assert.equal(await findOwnerSession(request, origin, removed, settings as never), null);
  assert.equal(await permitsOidcAccount(removed.config, session.accountId), false);
  for (claims of [{ sub: "other" }, { iss: "https://other.example" }, { aud: "other" }, { nonce: "bad" }, { exp: 1 }]) {
    assert.equal((await ask(callback, attempt)).status, 403);
  }
  claims = {};
  wrongKey = true;
  assert.equal((await ask(callback, attempt)).status, 403);
});
