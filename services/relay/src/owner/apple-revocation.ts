import { AppleRevocation, type RevokeAppleSignInReply } from "../api/owner-api.ts";
import { decodePkcs8Base64, importEs256Key, signEs256Jwt } from "../shared/es256.ts";
import { buildJsonReply, JSON_TYPE, NO_STORE } from "../shared/json-reply.ts";
import { isJsonObject } from "../shared/logic.ts";
import type { SignedInRequest } from "./owner-request.ts";

export interface AppleRevocationEnv {
  CLERK_SECRET_KEY?: string;
  APPLE_SIGN_IN_CLIENT_ID?: string;
  APPLE_SIGN_IN_TEAM_ID?: string;
  APPLE_SIGN_IN_KEY_ID?: string;
  APPLE_SIGN_IN_PRIVATE_KEY?: string;
}

interface AppleRevocationConfig {
  clerkSecretKey: string;
  clientId: string;
  teamId: string;
  keyId: string;
  signingKey: Uint8Array;
}

export type AppleRevocationConfigState = { kind: "configured"; config: AppleRevocationConfig } | { kind: "unset" } | { kind: "invalid" };

export const APPLE_ISSUER = "https://appleid.apple.com";
export const APPLE_REVOKE_URL = `${APPLE_ISSUER}/auth/revoke`;
const CLERK_API = "https://api.clerk.com/v1";
const CLIENT_SECRET_SECONDS = 300;
const FETCH_TIMEOUT_MS = 10_000;
const CLERK_SECRET_KEY = /^sk_(live|test)_[A-Za-z0-9]+$/;
const APPLE_CLIENT_ID = /^[A-Za-z0-9.-]{1,255}$/;
const APPLE_ID = /^[A-Z0-9]{10}$/;

export function parseAppleRevocationConfig(env: AppleRevocationEnv): AppleRevocationConfigState {
  const clerkSecretKey = env.CLERK_SECRET_KEY ?? "";
  const privateKey = env.APPLE_SIGN_IN_PRIVATE_KEY ?? "";
  if (clerkSecretKey === "" && privateKey === "") return { kind: "unset" };
  const clientId = env.APPLE_SIGN_IN_CLIENT_ID ?? "";
  const teamId = env.APPLE_SIGN_IN_TEAM_ID ?? "";
  const keyId = env.APPLE_SIGN_IN_KEY_ID ?? "";
  const signingKey = decodePkcs8Base64(privateKey);
  if (!CLERK_SECRET_KEY.test(clerkSecretKey) || !APPLE_CLIENT_ID.test(clientId) || !APPLE_ID.test(teamId) || !APPLE_ID.test(keyId) || signingKey === null) {
    console.warn("Apple sign-in removal configuration unreadable");
    return { kind: "invalid" };
  }
  return { kind: "configured", config: { clerkSecretKey, clientId, teamId, keyId, signingKey } };
}

export async function serveRevokeAppleSignIn({ env, session }: SignedInRequest): Promise<Response> {
  const state = parseAppleRevocationConfig(env);
  const result = state.kind === "configured" ? await revokeAppleSignIn(state.config, session.accountId) : AppleRevocation.NotSetUp;
  return buildJsonReply({ result } satisfies RevokeAppleSignInReply, 200, NO_STORE);
}

async function revokeAppleSignIn(config: AppleRevocationConfig, accountId: string): Promise<AppleRevocation> {
  try {
    const tokens = await listAppleTokens(config.clerkSecretKey, accountId);
    if (tokens.length === 0) return AppleRevocation.NotUsed;
    const clientSecret = await signClientSecret(config);
    for (const token of tokens) await revokeToken(config.clientId, clientSecret, token);
    return AppleRevocation.Revoked;
  } catch (error) {
    console.warn(error instanceof RefusedStep ? error.message : "Apple sign-in removal failed: network");
    return AppleRevocation.Failed;
  }
}

class RefusedStep extends Error {
  constructor(step: "clerk" | "apple", status: number) { super(`Apple sign-in removal failed: ${step} status=${status}`); }
}

async function listAppleTokens(clerkSecretKey: string, accountId: string): Promise<string[]> {
  const response = await fetch(`${CLERK_API}/users/${encodeURIComponent(accountId)}/oauth_access_tokens/oauth_apple`, {
    headers: { Authorization: `Bearer ${clerkSecretKey}`, Accept: JSON_TYPE },
    signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
  });
  if (response.status !== 200) throw new RefusedStep("clerk", response.status);
  const entries: unknown = await response.json();
  if (!Array.isArray(entries)) throw new RefusedStep("clerk", response.status);
  return entries.map((entry: unknown) => {
    if (!isJsonObject(entry) || typeof entry.token !== "string" || entry.token === "") throw new RefusedStep("clerk", response.status);
    return entry.token;
  });
}

async function signClientSecret({ clientId, teamId, keyId, signingKey }: AppleRevocationConfig): Promise<string> {
  const issuedAt = Math.floor(Date.now() / 1000);
  return signEs256Jwt(await importEs256Key(signingKey), keyId, {
    iss: teamId, iat: issuedAt, exp: issuedAt + CLIENT_SECRET_SECONDS, aud: APPLE_ISSUER, sub: clientId,
  });
}

async function revokeToken(clientId: string, clientSecret: string, token: string): Promise<void> {
  const response = await fetch(APPLE_REVOKE_URL, {
    method: "POST",
    body: new URLSearchParams({ client_id: clientId, client_secret: clientSecret, token, token_type_hint: "access_token" }),
    signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
  });
  if (response.status !== 200) throw new RefusedStep("apple", response.status);
}
