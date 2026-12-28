import { afterEach, mock, test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath, AppleRevocation } from "../../src/api/owner-api.ts";
import { APPLE_ISSUER, APPLE_REVOKE_URL, type AppleRevocationEnv, parseAppleRevocationConfig } from "../../src/owner/apple-revocation.ts";
import { buildWorld, ownerCookie, worker } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";

const CLIENT_ID = "app.example.signin";
const TEAM_ID = "TEAM123456";
const KEY_ID = "KEY1234567";
const CLERK_KEY = "sk_test_synthetic";
const APPLE_TOKEN = "apple-access-token";
const CLERK_TOKENS_URL = "https://api.clerk.com/v1/users/user_owner1/oauth_access_tokens/oauth_apple";

const keys = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]) as CryptoKeyPair;
const configured: AppleRevocationEnv = {
  CLERK_SECRET_KEY: CLERK_KEY, APPLE_SIGN_IN_CLIENT_ID: CLIENT_ID, APPLE_SIGN_IN_TEAM_ID: TEAM_ID, APPLE_SIGN_IN_KEY_ID: KEY_ID,
  APPLE_SIGN_IN_PRIVATE_KEY: Buffer.from(await crypto.subtle.exportKey("pkcs8", keys.privateKey)).toString("base64"),
};

afterEach(() => mock.restoreAll());

function captureWarnings(): string[] {
  const lines: string[] = [];
  mock.method(console, "warn", (...parts: unknown[]) => { lines.push(parts.join(" ")); });
  return lines;
}

async function askToRevoke(settings: AppleRevocationEnv, answer: (url: string) => Response) {
  const { env } = await buildWorld();
  const cookie = await ownerCookie("user_owner1");
  const calls: { url: string; init: RequestInit }[] = [];
  mock.method(globalThis, "fetch", async (url: string, init: RequestInit) => {
    calls.push({ url, init });
    return answer(url);
  });
  const res = await worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.RevokeAppleSignIn, {
    method: "POST", headers: { Origin: GATEWAY_ORIGIN, "Content-Type": "application/json", Cookie: cookie }, body: JSON.stringify({ isDeletingAccount: true }),
  }), { ...env, ...settings } as never);
  assert.equal(res.status, 200);
  return { result: (await res.json() as { result: string }).result, calls };
}

const answerWith = (clerk: () => Response, apple: () => Response) => (url: string) => url === APPLE_REVOKE_URL ? apple() : clerk();
const clerkTokens = (...tokens: string[]) => () => Response.json(tokens.map((token) => ({ object: "oauth_access_token", token, provider: "oauth_apple" })));
const status = (code: number) => () => new Response(null, { status: code });

function decodeJwtPart(part: string): Record<string, unknown> {
  return JSON.parse(Buffer.from(part, "base64url").toString());
}

test("the signed-in owner's Apple token from Clerk is sent to Apple with a secret signed for this app", async () => {
  const { result, calls } = await askToRevoke(configured, answerWith(clerkTokens(APPLE_TOKEN), status(200)));
  assert.equal(result, AppleRevocation.Revoked);
  assert.deepEqual(calls.map(({ url }) => url), [CLERK_TOKENS_URL, APPLE_REVOKE_URL]);
  assert.equal(new Headers(calls[0].init.headers).get("Authorization"), `Bearer ${CLERK_KEY}`);

  assert.equal(calls[1].init.method, "POST");
  const form = calls[1].init.body as URLSearchParams;
  assert.deepEqual([form.get("client_id"), form.get("token"), form.get("token_type_hint")], [CLIENT_ID, APPLE_TOKEN, "access_token"]);
  const [header, payload, signature] = form.get("client_secret")!.split(".");
  assert.deepEqual(decodeJwtPart(header), { alg: "ES256", kid: KEY_ID });
  const { iat, exp, ...claims } = decodeJwtPart(payload) as Record<string, number>;
  assert.deepEqual(claims, { iss: TEAM_ID, aud: APPLE_ISSUER, sub: CLIENT_ID });
  assert.equal(exp - iat, 300);
  assert.ok(Math.abs(iat - Date.now() / 1000) < 60);
  assert.ok(await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, keys.publicKey, Buffer.from(signature, "base64url"), Buffer.from(`${header}.${payload}`)));
});

test("an owner who never used Sign in with Apple sends nothing to Apple", async () => {
  const { result, calls } = await askToRevoke(configured, answerWith(clerkTokens(), status(200)));
  assert.equal(result, AppleRevocation.NotUsed);
  assert.deepEqual(calls.map(({ url }) => url), [CLERK_TOKENS_URL]);
});

test("a relay without the secrets reaches neither Clerk nor Apple", async () => {
  const { result, calls } = await askToRevoke({}, status(500));
  assert.equal(result, AppleRevocation.NotSetUp);
  assert.deepEqual(calls, []);
});

for (const [name, answer, line] of [
  ["Clerk refuses", answerWith(status(422), status(200)), "Apple sign-in removal failed: clerk status=422"],
  ["Clerk's answer can't be read", answerWith(() => Response.json([{ provider: "oauth_apple" }]), status(200)), "Apple sign-in removal failed: clerk status=200"],
  ["Apple refuses", answerWith(clerkTokens(APPLE_TOKEN), () => Response.json({ error: "invalid_client" }, { status: 400 })), "Apple sign-in removal failed: apple status=400"],
  ["the network fails", () => { throw new Error(`no route with ${APPLE_TOKEN}`); }, "Apple sign-in removal failed: network"],
] as const) {
  test(`when ${name} the answer is a failure and one line with no token or account`, async () => {
    const warnings = captureWarnings();
    const { result } = await askToRevoke(configured, answer);
    assert.equal(result, AppleRevocation.Failed);
    assert.deepEqual(warnings, [line]);
  });
}

test("the configuration is unset without either secret and unreadable when any part is wrong", () => {
  const warnings = captureWarnings();
  assert.deepEqual(parseAppleRevocationConfig({ ...configured, CLERK_SECRET_KEY: undefined, APPLE_SIGN_IN_PRIVATE_KEY: undefined }), { kind: "unset" });
  assert.equal(parseAppleRevocationConfig(configured).kind, "configured");
  assert.deepEqual(warnings, []);
  const invalid: AppleRevocationEnv[] = [
    { CLERK_SECRET_KEY: undefined }, { CLERK_SECRET_KEY: "pk_live_wrong" }, { APPLE_SIGN_IN_PRIVATE_KEY: undefined }, { APPLE_SIGN_IN_PRIVATE_KEY: "!" },
    { APPLE_SIGN_IN_CLIENT_ID: "a b" }, { APPLE_SIGN_IN_TEAM_ID: "SHORT" }, { APPLE_SIGN_IN_KEY_ID: undefined },
  ];
  for (const wrong of invalid) assert.deepEqual(parseAppleRevocationConfig({ ...configured, ...wrong }), { kind: "invalid" });
  assert.deepEqual(warnings, Array(invalid.length).fill("Apple sign-in removal configuration unreadable"));
});
