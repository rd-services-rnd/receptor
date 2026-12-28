import { test } from "node:test";
import assert from "node:assert/strict";
import { findOwnerSession, type OwnerAuth, parseOwnerAuth } from "../../src/owner/owner-auth.ts";
import { permitsOidcAccount } from "../../src/owner/owner-oidc.ts";
import { AGENT_SIGN_IN_SECONDS, findSignedSession, SESSION_COOKIE, SESSION_SECONDS, type SessionSigner, signSession } from "../../src/owner/relay-session.ts";
import { sha256Hex } from "../../src/shared/logic.ts";
import { buildWorld, changeClerkState, ownerCookie, publishableKey, routeKey, worker } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN, ISSUER, JWKS_URL } from "../support/owner-jwt.ts";

const HOST = "relay.example";
const ORIGIN = `https://${HOST}`;
const NOW_MS = 1_800_000_000_000;
const ISSUED = { accountId: "user_owner1", accountLabel: "owner@example.com", issuedAtMs: NOW_MS };
const SIGNER: SessionSigner = { signingKey: routeKey, proof: "proof" };
const BASE = { PUBLIC_HOST: HOST, GATEWAY_ROUTE_KEY: routeKey };
const CLERK = { ...BASE, OWNER_AUTH: "clerk", CLERK_ISSUER: ISSUER, CLERK_JWKS_URL: JWKS_URL, CLERK_PUBLISHABLE_KEY: publishableKey };
const OIDC = { ...BASE, OWNER_AUTH: "oidc", OIDC_ISSUER: ISSUER, OIDC_CLIENT_ID: "app", OIDC_SUBJECTS: '["owner","second"]' };

function parseAuth(settings: object): OwnerAuth {
  const auth = parseOwnerAuth(settings as never);
  assert.ok(auth);
  return auth;
}

function withCookie(value: string): Request {
  return new Request(ORIGIN, { headers: { Cookie: `${SESSION_COOKIE}=${value}` } });
}

function findAt(value: string, nowMs = NOW_MS, origin = ORIGIN, signer = SIGNER) {
  return findSignedSession(withCookie(value), origin, signer, nowMs);
}

function changeFirst(text: string): string {
  return (text.startsWith("a") ? "b" : "a") + text.slice(1);
}

function encode(value: unknown): string {
  return Buffer.from(JSON.stringify(value)).toString("base64url");
}

async function signNow(auth: OwnerAuth, accountId: string, issuedAtMs = Date.now()): Promise<Request> {
  return withCookie(await signSession(auth.signer, ORIGIN, { accountId, accountLabel: null, issuedAtMs }, SESSION_SECONDS));
}

test("a signed session names its account, its label and when it was issued", async () => {
  const found = await findAt(await signSession(SIGNER, ORIGIN, ISSUED, SESSION_SECONDS));
  assert.deepEqual(found && { accountId: found.accountId, accountLabel: found.accountLabel, issuedAtMs: found.issuedAtMs }, ISSUED);
});

test("a session with a changed payload, tag or version is refused", async () => {
  const value = await signSession(SIGNER, ORIGIN, ISSUED, SESSION_SECONDS);
  const [version, payload, tag] = value.split(".");
  const promoted = encode({ ...ISSUED, accountId: "user_other", expiresAtMs: NOW_MS + SESSION_SECONDS * 1000 });
  for (const changed of [
    `${version}.${promoted}.${tag}`, `${version}.${payload}A.${tag}`, `${version}.${payload}.${changeFirst(tag)}`, `${version}.${payload}.${tag}0`,
    `${version}.${payload}.${tag.slice(1)}`, `${version}.${payload}`, `1.${payload}.${tag}`, "",
  ]) assert.equal(await findAt(changed), null, changed);
});

test("a session made for another origin or under another signing key is refused", async () => {
  const value = await signSession(SIGNER, ORIGIN, ISSUED, SESSION_SECONDS);
  assert.equal(await findAt(value, NOW_MS, "https://other.example"), null);
  assert.equal(await findAt(value, NOW_MS, ORIGIN, { ...SIGNER, signingKey: "another-key" }), null);
});

test("a session ends exactly when its time is up", async () => {
  for (const seconds of [SESSION_SECONDS, AGENT_SIGN_IN_SECONDS]) {
    const value = await signSession(SIGNER, ORIGIN, ISSUED, seconds);
    assert.ok(await findAt(value, NOW_MS + seconds * 1000 - 1));
    assert.equal(await findAt(value, NOW_MS + seconds * 1000), null);
  }
});

test("a session issued in the future is refused", async () => {
  const value = await signSession(SIGNER, ORIGIN, ISSUED, SESSION_SECONDS);
  assert.equal(await findAt(value, NOW_MS - 1), null);
});

test("a session signed for one way of signing in is refused by every other", async () => {
  const { env } = await buildWorld();
  const hash = await sha256Hex("key");
  const auths = [CLERK, OIDC, { ...BASE, OWNER_KEY_HASH: hash }, { ...BASE, OWNER_AUTH: "none", SETUP_KEY_HASH: hash }].map(parseAuth);
  for (const signed of auths) for (const asked of auths.filter((auth) => auth !== signed)) {
    for (const account of ["key", "none", "user_owner1"]) {
      assert.equal(await findOwnerSession(await signNow(signed, account), ORIGIN, asked, env as never), null, `${signed.kind} at ${asked.kind}`);
    }
  }
});

test("rotating the owner key ends the sessions it gave", async () => {
  const { env } = await buildWorld();
  const before = parseAuth({ ...BASE, OWNER_KEY_HASH: await sha256Hex("first") });
  const after = parseAuth({ ...BASE, OWNER_KEY_HASH: await sha256Hex("second") });
  const request = await signNow(before, "key");
  assert.ok(await findOwnerSession(request, ORIGIN, before, env as never));
  assert.equal(await findOwnerSession(request, ORIGIN, after, env as never), null);
});

test("taking a subject off OIDC_SUBJECTS ends that subject's session and no other", async () => {
  const { env } = await buildWorld();
  const before = parseAuth(OIDC);
  const after = parseAuth({ ...OIDC, OIDC_SUBJECTS: '["second"]' });
  assert.ok(before.kind === "oidc" && after.kind === "oidc");
  const accounts = await Promise.all(["owner", "second"].map(async (subject) =>
    "oidc_" + await sha256Hex(JSON.stringify(["oidc", before.config.issuer.href, before.config.client.client_id, subject]))));
  for (const account of accounts) assert.equal(await permitsOidcAccount(before.config, account), true);
  const [removed, kept] = await Promise.all(accounts.map((account) => signNow(before, account)));
  assert.ok(await findOwnerSession(removed, ORIGIN, before, env as never));
  assert.equal(await findOwnerSession(removed, ORIGIN, after, env as never), null);
  assert.ok(await findOwnerSession(kept, ORIGIN, after, env as never));
});

test("a block ends every session, and lifting it lets in only a later sign-in", async () => {
  const { env } = await buildWorld();
  const auth = parseAuth(CLERK);
  const issuedBefore = await signNow(auth, "user_owner1");
  assert.ok(await findOwnerSession(issuedBefore, ORIGIN, auth, env as never));
  await changeClerkState(env, "user_owner1", "banned", 1);
  await new Promise((resolve) => setTimeout(resolve, 5));
  for (const request of [issuedBefore, await signNow(auth, "user_owner1")]) assert.equal(await findOwnerSession(request, ORIGIN, auth, env as never), null);
  await changeClerkState(env, "user_owner1", "active", 2);
  assert.equal(await findOwnerSession(issuedBefore, ORIGIN, auth, env as never), null);
  assert.ok(await findOwnerSession(await signNow(auth, "user_owner1"), ORIGIN, auth, env as never));
});

test("signing out ends a copied cookie at once and no other session", async () => {
  const { env } = await buildWorld();
  const [copied, other] = await Promise.all([Date.now() - 1000, Date.now()].map((issuedAtMs) => ownerCookie("user_owner1", { issuedAtMs })));
  const read = async (cookie: string) => (await worker.fetch(new Request(`${GATEWAY_ORIGIN}/api/overview`, { headers: { Cookie: cookie } }), env as never)).status;
  assert.deepEqual([await read(copied), await read(other)], [200, 200]);
  const signedOut = await worker.fetch(new Request(`${GATEWAY_ORIGIN}/signout`, { method: "POST", headers: { Cookie: copied, Origin: GATEWAY_ORIGIN } }), env as never);
  assert.equal(signedOut.status, 204);
  assert.deepEqual([await read(copied), await read(other)], [401, 200]);
});

test("a signed-out session is remembered only until it would have expired", async () => {
  const { env, owners } = await buildWorld();
  const owner = (env.OWNER as { get: (name: string) => { endSession: (ref: string, expiresAtMs: number, nowMs: number) => void } }).get("user_owner1");
  owner.endSession("first", NOW_MS + 10, NOW_MS);
  owner.endSession("second", NOW_MS + 20, NOW_MS + 10);
  const kept = [...owners.get("user_owner1")!.rows.keys()].filter((key) => key.startsWith("ended-session/"));
  assert.deepEqual(kept, ["ended-session/second"]);
});
