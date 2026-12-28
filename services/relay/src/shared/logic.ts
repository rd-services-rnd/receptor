export { isJsonObject } from "./json-object.ts";

export const ID_RE = /^[0-9a-f]{12}$/;

export function isControlHost(host: string, zone?: string, control?: string): boolean {
  return !!zone && !!control && host === `${control}.${zone}`;
}

export function isRelayZoneHost(host: string, zone: string): boolean {
  const zoneName = zone.toLowerCase();
  return host === zoneName || host.endsWith(`.${zoneName}`);
}

export function hex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

export function randomHex(bytes: number): string {
  return hex(crypto.getRandomValues(new Uint8Array(bytes)));
}

export async function sha256Hex(s: string): Promise<string> {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return hex(new Uint8Array(d));
}

export function isSameHex(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let x = 0;
  for (let i = 0; i < a.length; i++) x |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return x === 0;
}

export async function hmacSha256Hex(key: string, message: string | Uint8Array): Promise<string> {
  const hmac = await crypto.subtle.importKey("raw", new TextEncoder().encode(key), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const bytes = typeof message === "string" ? new TextEncoder().encode(message) : message;
  return hex(new Uint8Array(await crypto.subtle.sign("HMAC", hmac, bytes)));
}

export function encodeBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function decodeBase64Url(text: string): Uint8Array | null {
  if (!/^[A-Za-z0-9_-]*$/.test(text)) return null;
  try {
    const binary = atob(text.replace(/-/g, "+").replace(/_/g, "/"));
    return Uint8Array.from(binary, (c) => c.charCodeAt(0));
  } catch {
    console.warn("Base64url text unreadable");
    return null;
  }
}

export interface PhoneBearer {
  id: string;
  secret: string;
}

export function parseBearer(header: string | null): PhoneBearer | null {
  const m = /^Bearer\s+([0-9a-f]{12})\.([0-9a-f]{64})$/i.exec(header?.trim() ?? "");
  return m ? { id: m[1].toLowerCase(), secret: m[2].toLowerCase() } : null;
}

const LAST_DATE_MS = 8.64e15;

export function toTime(value: unknown): number | null {
  return typeof value === "number" && Number.isSafeInteger(value) && value > 0 && value <= LAST_DATE_MS ? value : null;
}

export function concatBytes(first: Uint8Array, second: Uint8Array): Uint8Array {
  const bytes = new Uint8Array(first.length + second.length);
  bytes.set(first);
  bytes.set(second, first.length);
  return bytes;
}

export function toCount(value: unknown): number | null {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0 ? value : null;
}

export async function buildPkceChallenge(verifier: string): Promise<string> {
  return encodeBase64Url(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier))));
}
