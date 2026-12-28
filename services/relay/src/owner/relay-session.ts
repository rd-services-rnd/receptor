import { decodeBase64Url, encodeBase64Url, hmacSha256Hex, isJsonObject, isSameHex, sha256Hex } from "../shared/logic.ts";
import { buildCookie, ACCOUNT_ID, findCookie, type OwnerSession } from "./owner-session.ts";

export interface SessionSigner {
  signingKey: string;
  proof: string;
}

export interface RelaySession extends OwnerSession {
  issuedAtMs: number;
}

export interface SignedSession extends RelaySession {
  expiresAtMs: number;
  ref: string;
}

export const SESSION_COOKIE = "__Host-receptor";
export const SESSION_SECONDS = 12 * 60 * 60;
export const AGENT_SIGN_IN_SECONDS = 15 * 60;
const VERSION = "2";
const SESSION = /^2\.([A-Za-z0-9_-]{1,1024})\.([a-f0-9]{64})$/;

function toTag(signer: SessionSigner, origin: string, payload: string): Promise<string> {
  return hmacSha256Hex(signer.signingKey, ["relay-session", VERSION, origin, signer.proof, payload].join("\n"));
}

export function buildSessionCookie(value: string, seconds: number): string {
  return buildCookie(SESSION_COOKIE, value, seconds);
}

export async function signSession(signer: SessionSigner, origin: string, session: RelaySession, seconds: number): Promise<string> {
  const { accountId, accountLabel, issuedAtMs } = session;
  const fields = { accountId, accountLabel, issuedAtMs, expiresAtMs: issuedAtMs + seconds * 1000 };
  const payload = encodeBase64Url(new TextEncoder().encode(JSON.stringify(fields)));
  return `${VERSION}.${payload}.${await toTag(signer, origin, payload)}`;
}

export async function findSignedSession(req: Request, origin: string, signer: SessionSigner, nowMs: number): Promise<SignedSession | null> {
  const match = SESSION.exec(findCookie(req.headers.get("Cookie"), SESSION_COOKIE) ?? "");
  if (!match || !isSameHex(match[2], await toTag(signer, origin, match[1]))) return null;
  const session = parseSessionFields(match[1]);
  if (session === null || session.issuedAtMs > nowMs || nowMs >= session.expiresAtMs) return null;
  return { ...session, ref: await sha256Hex(match[2]) };
}

function parseSessionFields(payload: string): (RelaySession & { expiresAtMs: number }) | null {
  try {
    const value: unknown = JSON.parse(new TextDecoder().decode(decodeBase64Url(payload) ?? new Uint8Array()));
    if (!isJsonObject(value)) return null;
    const { accountId, accountLabel, issuedAtMs, expiresAtMs } = value;
    if (typeof accountId !== "string" || !ACCOUNT_ID.test(accountId) || (accountLabel !== null && typeof accountLabel !== "string")) return null;
    return typeof issuedAtMs === "number" && typeof expiresAtMs === "number" ? { accountId, accountLabel, issuedAtMs, expiresAtMs } : null;
  } catch {
    console.warn("Relay session unreadable");
    return null;
  }
}
