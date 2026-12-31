import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { buildWorld, changeClerkState, ownerCookie, worker } from "../support/gateway-world.ts";
import { findOwnerSession, parseOwnerAuth } from "../../src/owner/owner-auth.ts";
import { GATEWAY_ORIGIN, serveJwks, signOwnerToken, type TokenOptions } from "../support/owner-jwt.ts";

let restore: () => void;
before(() => { restore = serveJwks(); });
after(() => restore());

type World = Awaited<ReturnType<typeof buildWorld>>;

async function signIn({ env }: World, options: TokenOptions = {}, next = "/link"): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}/signin`, {
    method: "POST", headers: { Origin: GATEWAY_ORIGIN }, body: new URLSearchParams({ token: await signOwnerToken("user_owner1", options), next }),
  }), env as never);
}

test("a Clerk token posted to sign-in gives a 12-hour relay session and goes back to the page asked for", async () => {
  const world = await buildWorld();
  const res = await signIn(world, { claims: { email: "owner@example.com" } });
  assert.deepEqual([res.status, res.headers.get("Location"), res.headers.get("Cache-Control")], [303, "/link", "no-store"]);
  const [session, attempt] = res.headers.getSetCookie();
  assert.match(session, /^__Host-receptor=2\.[A-Za-z0-9_-]+\.[a-f0-9]{64}; Path=\/; Max-Age=43200; Secure; HttpOnly; SameSite=Lax$/);
  assert.equal(attempt, "__Host-receptor-attempt=1; Path=/; Max-Age=10; Secure; HttpOnly; SameSite=Lax");
  const opening = new Request(GATEWAY_ORIGIN, { headers: { Cookie: session.split(";")[0] } });
  assert.equal((await worker.fetch(opening, world.env as never)).status, 200);
  const env = { ...world.env, OWNER_AUTH: "clerk" } as never;
  const signedIn = await findOwnerSession(opening, GATEWAY_ORIGIN, parseOwnerAuth(env)!, env);
  assert.deepEqual([signedIn?.accountId, signedIn?.accountLabel], ["user_owner1", "owner@example.com"]);
});

test("a token Clerk didn't sign for this site gives no session", async () => {
  const world = await buildWorld();
  for (const options of [{ signWithOtherKey: true }, { claims: { azp: "https://evil.example" } }, { claims: { exp: 1 } }]) {
    const res = await signIn(world, options);
    assert.equal(res.status, 401);
    assert.deepEqual(res.headers.getSetCookie(), []);
    assert.match(await res.text(), /<h1>Sign-in didn't finish<\/h1>/);
  }
});

test("a blocked account's token gives no session", async () => {
  const world = await buildWorld();
  await changeClerkState(world.env, "user_owner1", "banned", 1);
  const res = await signIn(world);
  assert.equal(res.status, 401);
  assert.deepEqual(res.headers.getSetCookie(), []);
});

test("sign-in goes back only to this site's own signed-in pages", async () => {
  const world = await buildWorld();
  for (const next of ["", "https://evil.example/link", "//evil.example/link", "/\\evil.example", "/mcp", "/signin", "/usage"]) {
    const res = await signIn(world, {}, next);
    assert.equal(res.status, 400, next);
    assert.deepEqual(res.headers.getSetCookie(), [], next);
  }
});

test("signing out clears the relay session and tells the sign-in page to end Clerk's, with or without a session", async () => {
  const { env } = await buildWorld();
  for (const cookie of [await ownerCookie(), ""]) {
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/signout`, { method: "POST", headers: { Origin: GATEWAY_ORIGIN, Cookie: cookie } }), env as never);
    assert.equal(res.status, 204);
    assert.deepEqual(res.headers.getSetCookie(), [
      "__Host-receptor=; Path=/; Max-Age=0; Secure; HttpOnly; SameSite=Lax",
      "__Host-receptor-attempt=; Path=/; Max-Age=0; Secure; HttpOnly; SameSite=Lax",
      "__Host-receptor-signed-out=1; Path=/; Max-Age=600; Secure; SameSite=Lax",
    ]);
  }
});

async function askForOtherAccount(env: World["env"], next: string, cookie: string): Promise<Response> {
  return worker.fetch(new Request(`${GATEWAY_ORIGIN}/other-account`, {
    method: "POST", headers: { Origin: GATEWAY_ORIGIN, Cookie: cookie }, body: new URLSearchParams({ next }),
  }), env as never);
}

test("using a different account ends both sessions and comes back to the same link after a new sign-in", async () => {
  const { env } = await buildWorld();
  const page = "/enrol?challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&joinsAgents=true";
  const cookie = await ownerCookie();
  const open = () => worker.fetch(new Request(GATEWAY_ORIGIN + page, { headers: { Cookie: cookie } }), env as never);
  assert.equal((await open()).status, 200);
  const res = await askForOtherAccount(env, page, cookie);
  const signIn = `/signin?next=${encodeURIComponent(page)}`;
  assert.deepEqual([res.status, res.headers.get("Location"), res.headers.get("Cache-Control")], [303, signIn, "no-store"]);
  assert.deepEqual(res.headers.getSetCookie(), [
    "__Host-receptor=; Path=/; Max-Age=0; Secure; HttpOnly; SameSite=Lax",
    "__Host-receptor-attempt=; Path=/; Max-Age=0; Secure; HttpOnly; SameSite=Lax",
    "__Host-receptor-signed-out=1; Path=/; Max-Age=600; Secure; SameSite=Lax",
  ]);
  const reopened = await open();
  assert.deepEqual([reopened.status, reopened.headers.get("Location")], [302, signIn]);
});

test("using a different account keeps the session when the page to come back to isn't this site's own", async () => {
  const { env } = await buildWorld();
  const cookie = await ownerCookie();
  for (const next of ["", "https://evil.example/enrol", "//evil.example/enrol", "/other-account"]) {
    const res = await askForOtherAccount(env, next, cookie);
    assert.deepEqual([res.status, res.headers.getSetCookie()], [400, []], next);
  }
  assert.equal((await worker.fetch(new Request(`${GATEWAY_ORIGIN}/link`, { headers: { Cookie: cookie } }), env as never)).status, 200);
});
