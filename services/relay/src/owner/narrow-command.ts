import { encodeBase64Url, ID_RE, isJsonObject } from "../shared/logic.ts";

export enum NarrowKind {
  Pause = "pause",
  SignOut = "sign_out",
  Revoke = "revoke",
  DisconnectAll = "disconnect_all",
  PauseAgent = "pause_agent",
}

export type NarrowCommand = { kind: NarrowKind.Pause } | { kind: NarrowKind.SignOut | NarrowKind.Revoke | NarrowKind.PauseAgent; ref: string } | { kind: NarrowKind.DisconnectAll };

export type NarrowSigningKey = { kind: "key"; key: CryptoKey } | { kind: "unset" } | { kind: "unreadable" };

export interface NarrowEnv {
  RELAY_NARROW_KEY?: string;
  RELAY_PUBLIC_KEY?: string;
}

export interface SignedNarrowBody {
  seq: number;
  kind: NarrowKind;
  ref: string;
  signature: string;
}

export const STATEMENT_LABEL = "receptor-relay-v1";
const STATEMENT_PURPOSE = "narrow";
const P256_PKCS8_BASE64 = /^MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQg[A-Za-z0-9+/]{136}$/;
const ECDSA_P256 = { name: "ECDSA", namedCurve: "P-256" } as const;
const ECDSA_SHA256 = { name: "ECDSA", hash: "SHA-256" } as const;
const P256_ORDER = 0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551n;
const P256_COORDINATE_BYTES = 32;

export function toRefText(command: NarrowCommand): string {
  return "ref" in command ? command.ref : "";
}

export function buildNarrowStatement(phoneId: string, seq: number, command: NarrowCommand): Uint8Array {
  if (!ID_RE.test(phoneId) || !Number.isSafeInteger(seq) || seq < 1) throw new Error("Narrow statement fields out of range");
  return new TextEncoder().encode([STATEMENT_LABEL, STATEMENT_PURPOSE, phoneId, String(seq), command.kind, toRefText(command)].join("\n"));
}

export async function parseNarrowSigningKey(env: NarrowEnv): Promise<NarrowSigningKey> {
  const text = env.RELAY_NARROW_KEY;
  if (text === undefined || text === "") return { kind: "unset" };
  if (!P256_PKCS8_BASE64.test(text)) return reportUnreadableKey();
  try {
    const bytes = Uint8Array.from(atob(text), (c) => c.charCodeAt(0));
    return { kind: "key", key: await crypto.subtle.importKey("pkcs8", bytes, ECDSA_P256, false, ["sign"]) };
  } catch {
    return reportUnreadableKey();
  }
}

function reportUnreadableKey(): NarrowSigningKey {
  console.warn("Narrow signing key unreadable");
  return { kind: "unreadable" };
}

export async function signNarrowCommand(key: CryptoKey, phoneId: string, seq: number, command: NarrowCommand): Promise<SignedNarrowBody> {
  return { seq, kind: command.kind, ref: toRefText(command), signature: await signStatement(key, buildNarrowStatement(phoneId, seq, command)) };
}

export async function signStatement(key: CryptoKey, statement: Uint8Array): Promise<string> {
  const signature = new Uint8Array(await crypto.subtle.sign(ECDSA_SHA256, key, statement));
  return encodeBase64Url(toLowS(signature));
}

export function toLowS(signature: Uint8Array): Uint8Array {
  if (signature.length !== 2 * P256_COORDINATE_BYTES) throw new Error("Narrow signature is not r and s of 32 bytes each");
  const r = signature.subarray(0, P256_COORDINATE_BYTES);
  const s = toBigInt(signature.subarray(P256_COORDINATE_BYTES));
  if (s <= P256_ORDER / 2n) return signature;
  const low = new Uint8Array(signature.length);
  low.set(r);
  low.set(toFixedWidth(P256_ORDER - s), P256_COORDINATE_BYTES);
  return low;
}

function toBigInt(bytes: Uint8Array): bigint {
  return bytes.reduce((value, byte) => (value << 8n) | BigInt(byte), 0n);
}

function toFixedWidth(value: bigint): Uint8Array {
  const bytes = new Uint8Array(P256_COORDINATE_BYTES);
  for (let i = P256_COORDINATE_BYTES - 1, rest = value; i >= 0; i--, rest >>= 8n) bytes[i] = Number(rest & 0xffn);
  return bytes;
}

export type NarrowResult = "applied" | "refused";

const NARROW_RESULTS: ReadonlySet<string> = new Set(["applied", "refused"]);

export function parseNarrowResult(text: string): NarrowResult | null {
  try {
    const value: unknown = JSON.parse(text);
    if (!isJsonObject(value) || Object.keys(value).join(",") !== "result" || typeof value.result !== "string" || !NARROW_RESULTS.has(value.result)) return null;
    return value.result as NarrowResult;
  } catch {
    return null;
  }
}

export type NarrowSeq = { kind: "seq"; seq: number } | { kind: "exhausted" };

export function toNextNarrowSeq(lastIssued: unknown, nowMs: number): NarrowSeq {
  const last = typeof lastIssued === "number" && Number.isSafeInteger(lastIssued) && lastIssued > 0 ? lastIssued : 0;
  const next = Math.max(Math.floor(nowMs), last + 1);
  return Number.isSafeInteger(next) ? { kind: "seq", seq: next } : { kind: "exhausted" };
}

const P256_SPKI_BASE64 = /^MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE[A-Za-z0-9+/]{85}[AQgw]==$/;
const KEY_CHECK = new TextEncoder().encode(STATEMENT_LABEL + "\ndiscovery");

export async function findMatchingPublicKey(env: NarrowEnv): Promise<string | null> {
  const text = env.RELAY_PUBLIC_KEY;
  if (!text || !P256_SPKI_BASE64.test(text)) return null;
  const signing = await parseNarrowSigningKey(env);
  if (signing.kind !== "key") return null;
  try {
    const bytes = Uint8Array.from(atob(text), (c) => c.charCodeAt(0));
    const key = await crypto.subtle.importKey("spki", bytes, ECDSA_P256, false, ["verify"]);
    const proof = await crypto.subtle.sign(ECDSA_SHA256, signing.key, KEY_CHECK);
    return await crypto.subtle.verify(ECDSA_SHA256, key, proof, KEY_CHECK) ? text : null;
  } catch {
    console.warn("Relay key verification failed");
    return null;
  }
}
