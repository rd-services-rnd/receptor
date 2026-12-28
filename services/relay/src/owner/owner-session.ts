import { parseJsonObject } from "../shared/json-object.ts";
import { decodeBase64Url, isJsonObject } from "../shared/logic.ts";
import type { RelaySession } from "./relay-session.ts";

export interface OwnerSignInEnv {
  CLERK_ISSUER?: string;
  CLERK_JWKS_URL?: string;
  CLERK_PUBLISHABLE_KEY?: string;
}

export interface OwnerSignIn {
  issuer: string;
  jwksUrl: string;
  publishableKey: string;
}

export interface OwnerSession {
  accountId: string;
  accountLabel: string | null;
}

export type KeySetSource = (url: string) => Promise<unknown>;

const KEY_SET_CACHE_SECONDS = 600;
const CLOCK_SKEW_SECONDS = 5;
export const ACCOUNT_ID = /^[A-Za-z0-9_-]{1,128}$/;
const ACCOUNT_LABEL_MIN_LENGTH = 3;
const ACCOUNT_LABEL_MAX_LENGTH = 254;
const ACCOUNT_LABEL_VISIBLE_ASCII = /^[!-~]+$/;
const SIGNING = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" } as const;

export function parseOwnerSignIn(env: OwnerSignInEnv): OwnerSignIn | null {
  const issuer = parseHttpsUrl(env.CLERK_ISSUER);
  const jwksUrl = parseHttpsUrl(env.CLERK_JWKS_URL);
  const publishableKey = env.CLERK_PUBLISHABLE_KEY?.trim();
  if (!issuer || !jwksUrl || !publishableKey) return null;
  return { issuer, jwksUrl, publishableKey };
}

function parseHttpsUrl(value: string | undefined): string | null {
  if (!value) return null;
  try {
    const url = new URL(value);
    return url.protocol === "https:" ? value.replace(/\/+$/, "") : null;
  } catch {
    console.warn("Owner sign-in address unreadable");
    return null;
  }
}

export function buildCookie(name: string, value: string, seconds: number): string {
  return `${name}=${value}; Path=/; Max-Age=${seconds}; Secure; HttpOnly; SameSite=Lax`;
}

export function findCookie(header: string | null, name: string): string | null {
  for (const part of (header ?? "").split(";")) {
    const at = part.indexOf("=");
    if (at > 0 && part.slice(0, at).trim() === name) return part.slice(at + 1).trim();
  }
  return null;
}

export async function fetchCachedKeySet(url: string): Promise<unknown> {
  const res = await fetch(url, { headers: { Accept: "application/json" }, cf: { cacheTtl: KEY_SET_CACHE_SECONDS, cacheEverything: true } });
  if (!res.ok) throw new Error(`key set status ${res.status}`);
  return res.json();
}

async function findKey(fetchKeySet: KeySetSource, url: string, kid: string): Promise<JsonWebKey | null> {
  try {
    return parseKeySet(await fetchKeySet(url)).find((k) => (k as { kid?: unknown }).kid === kid) ?? null;
  } catch {
    console.warn("Owner key set fetch failed");
    return null;
  }
}

function parseKeySet(value: unknown): JsonWebKey[] {
  if (!isJsonObject(value) || !Array.isArray(value.keys)) return [];
  return value.keys.filter((k): k is JsonWebKey => isJsonObject(k) && k.kty === "RSA" && typeof k.kid === "string");
}

export async function verifyClerkToken(
  token: string | null, signIn: OwnerSignIn, gatewayOrigin: string, nowMs: number, fetchKeySet: KeySetSource,
): Promise<RelaySession | null> {
  const parts = token?.split(".");
  if (!parts || parts.length !== 3) return null;
  const [headerPart, payloadPart, signaturePart] = parts;
  const header = parseJsonPart(headerPart);
  const payload = parseJsonPart(payloadPart);
  const signature = decodeBase64Url(signaturePart);
  if (!header || !payload || !signature || header.alg !== "RS256" || typeof header.kid !== "string") return null;
  if (!isClaimsValid(payload, signIn.issuer, gatewayOrigin, nowMs / 1000)) return null;
  const jwk = await findKey(fetchKeySet, signIn.jwksUrl, header.kid);
  if (!jwk) return null;
  const isSigned = await verifySignature(jwk, signature, `${headerPart}.${payloadPart}`);
  if (!isSigned) return null;
  return { accountId: payload.sub as string, accountLabel: parseAccountLabel(payload.email), issuedAtMs: Math.min((payload.iat as number) * 1000, nowMs) };
}

export function parseAccountLabel(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const label = value.trim();
  const isLengthOk = label.length >= ACCOUNT_LABEL_MIN_LENGTH && label.length <= ACCOUNT_LABEL_MAX_LENGTH;
  return isLengthOk && ACCOUNT_LABEL_VISIBLE_ASCII.test(label) && hasOneAtBetweenOtherCharacters(label) ? label : null;
}

function hasOneAtBetweenOtherCharacters(label: string): boolean {
  const at = label.indexOf("@");
  return at > 0 && at < label.length - 1 && label.indexOf("@", at + 1) < 0;
}

function isClaimsValid(payload: Record<string, unknown>, issuer: string, gatewayOrigin: string, nowSeconds: number): boolean {
  const { iss, sub, exp, iat, nbf, azp } = payload;
  if (iss !== issuer || typeof sub !== "string" || !ACCOUNT_ID.test(sub)) return false;
  if (typeof exp !== "number" || exp <= nowSeconds - CLOCK_SKEW_SECONDS) return false;
  if (typeof iat !== "number" || !Number.isSafeInteger(iat)) return false;
  if (nbf !== undefined && (typeof nbf !== "number" || nbf > nowSeconds + CLOCK_SKEW_SECONDS)) return false;
  return azp === gatewayOrigin;
}

async function verifySignature(jwk: JsonWebKey, signature: Uint8Array, signed: string): Promise<boolean> {
  try {
    const key = await crypto.subtle.importKey("jwk", { kty: jwk.kty, n: jwk.n, e: jwk.e }, SIGNING, false, ["verify"]);
    return await crypto.subtle.verify(SIGNING, key, signature, new TextEncoder().encode(signed));
  } catch {
    console.warn("Owner session key unusable");
    return false;
  }
}

function parseJsonPart(part: string): Record<string, unknown> | null {
  const bytes = decodeBase64Url(part);
  if (!bytes) return null;
  return parseJsonObject(new TextDecoder().decode(bytes), "Owner session part unreadable");
}

