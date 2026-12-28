import { test } from "node:test";
import assert from "node:assert/strict";
import { ACCOUNT_TEST_VECTOR } from "../support/account-vector.ts";
import { fetchCachedKeySet, findCookie, parseAccountLabel, parseOwnerSignIn, verifyClerkToken } from "../../src/owner/owner-session.ts";
import { GATEWAY_ORIGIN, ISSUER, JWKS_URL, PUBLIC_JWK, signOwnerToken } from "../support/owner-jwt.ts";

const signIn = { issuer: ISSUER, jwksUrl: JWKS_URL, publishableKey: "pk_test_synthetic" };

function keysServed(calls: string[] = []) {
  return async (url: string) => { calls.push(url); return { keys: [PUBLIC_JWK] }; };
}

const NOW_MS = Math.floor(Date.now() / 1000) * 1000;

async function verify(token: string | null) {
  return verifyClerkToken(token, signIn, GATEWAY_ORIGIN, NOW_MS, keysServed());
}

function signedAtNow(claims: Record<string, unknown> = {}): Promise<string> {
  return signOwnerToken("user_owner1", { claims: { iat: NOW_MS / 1000, ...claims } });
}

test("owner sign-in is set up only when the issuer, key set address and publishable key are all configured", () => {
  const env = { CLERK_ISSUER: ISSUER, CLERK_JWKS_URL: JWKS_URL, CLERK_PUBLISHABLE_KEY: "pk_test_synthetic" };
  assert.deepEqual(parseOwnerSignIn(env), signIn);
  assert.equal(parseOwnerSignIn({ ...env, CLERK_ISSUER: undefined }), null);
  assert.equal(parseOwnerSignIn({ ...env, CLERK_JWKS_URL: "" }), null);
  assert.equal(parseOwnerSignIn({ ...env, CLERK_PUBLISHABLE_KEY: undefined }), null);
  assert.equal(parseOwnerSignIn({ ...env, CLERK_JWKS_URL: "http://clerk.example.test/jwks" }), null);
  assert.equal(parseOwnerSignIn({ ...env, CLERK_ISSUER: "not a url" }), null);
});

test("a session signed by the configured key set names the owner's account, and its email when the token carries a usable one", async () => {
  assert.deepEqual(await verify(await signedAtNow()), { accountId: "user_owner1", accountLabel: null, issuedAtMs: NOW_MS });
  assert.deepEqual(await verify(await signedAtNow({ email: "owner@example.com" })), { accountId: "user_owner1", accountLabel: "owner@example.com", issuedAtMs: NOW_MS });
  assert.deepEqual(await verify(await signedAtNow({ email: "not an email" })), { accountId: "user_owner1", accountLabel: null, issuedAtMs: NOW_MS });
});

test("an account label is the trimmed ASCII text of 3 to 254 characters with one at sign that is neither first nor last", () => {
  for (const [input, expected] of ACCOUNT_TEST_VECTOR.accepted) assert.equal(parseAccountLabel(input), expected, JSON.stringify(input));
  for (const input of ACCOUNT_TEST_VECTOR.refused) assert.equal(parseAccountLabel(input), null, JSON.stringify(input));
});

test("a value that is not text is not an account label", () => {
  for (const value of [undefined, null, 5, {}, ["owner@example.com"]]) assert.equal(parseAccountLabel(value), null, JSON.stringify(value));
});

test("a session is refused when it is expired, not yet valid, from another issuer or for another site", async () => {
  const now = Math.floor(Date.now() / 1000);
  assert.equal(await verify(await signOwnerToken("user_a", { claims: { exp: now - 30 } })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { claims: { nbf: now + 60 } })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { claims: { iss: "https://clerk.other.test" } })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { claims: { azp: "https://evil.example" } })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { claims: { azp: undefined } })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { claims: { exp: "later" } })), null);
});

test("a session is refused when its signature, key id or algorithm is wrong", async () => {
  assert.equal(await verify(await signOwnerToken("user_a", { signWithOtherKey: true })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { header: { kid: "unknown" } })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { header: { alg: "none" } })), null);
  assert.equal(await verify(await signOwnerToken("user_a", { header: { alg: "HS256" } })), null);
});

test("a session with no usable account id or no token at all is refused", async () => {
  assert.equal(await verify(await signOwnerToken("")), null);
  assert.equal(await verify(await signOwnerToken("user a/b")), null);
  assert.equal(await verify(null), null);
  assert.equal(await verify("not.a.jwt"), null);
  assert.equal(await verify("x"), null);
});

test("the key set is fetched only for a well-formed, current session, through Cloudflare's cache", async () => {
  const calls: string[] = [];
  const expired = await signOwnerToken("user_a", { claims: { exp: Math.floor(Date.now() / 1000) - 30 } });
  assert.equal(await verifyClerkToken(expired, signIn, GATEWAY_ORIGIN, Date.now(), keysServed(calls)), null);
  assert.equal(await verifyClerkToken("x", signIn, GATEWAY_ORIGIN, Date.now(), keysServed(calls)), null);
  assert.deepEqual(calls, []);
  const original = globalThis.fetch;
  let init: RequestInit & { cf?: { cacheTtl?: number } } = {};
  globalThis.fetch = (async (_url: string, given: RequestInit) => { init = given; return Response.json({ keys: [PUBLIC_JWK] }); }) as unknown as typeof fetch;
  try {
    assert.deepEqual(await fetchCachedKeySet(JWKS_URL), { keys: [PUBLIC_JWK] });
    assert.ok((init.cf?.cacheTtl ?? 0) > 0);
  } finally { globalThis.fetch = original; }
});

test("a sign-in counts from when Clerk issued the token, never from later than now, and a token with no issue time is refused", async () => {
  const issuedAt = NOW_MS / 1000;
  assert.equal((await verify(await signedAtNow({ iat: issuedAt - 30 })))?.issuedAtMs, NOW_MS - 30_000);
  assert.equal((await verify(await signedAtNow({ iat: issuedAt + 3 })))?.issuedAtMs, NOW_MS);
  for (const iat of [undefined, "now", issuedAt + 0.5]) assert.equal(await verify(await signedAtNow({ iat })), null, String(iat));
});

test("a cookie is found by its exact name", () => {
  assert.equal(findCookie("a=1; __Host-receptor=2.pay.tag; b=2", "__Host-receptor"), "2.pay.tag");
  assert.equal(findCookie("__Host-receptor-attempt=1", "__Host-receptor"), null);
  assert.equal(findCookie(null, "__Host-receptor"), null);
});
