import { concatBytes, decodeBase64Url, encodeBase64Url, isJsonObject } from "../shared/logic.ts";
import type { Env } from "../env.ts";

const KEY_BYTES = 32;
const IV_BYTES = 12;
const TAG_BYTES = 16;
const text = new TextEncoder();

export function createSetKey(): string {
  return encodeBase64Url(crypto.getRandomValues(new Uint8Array(KEY_BYTES)));
}

export function findSetSecret(env: Env): string | null {
  if (!env.DEVICE_SET_KEY || !env.AGENT_SET) return null;
  return decodeBase64Url(env.DEVICE_SET_KEY)?.length === KEY_BYTES ? env.DEVICE_SET_KEY : null;
}

async function importKey(secret: string): Promise<CryptoKey> {
  const key = decodeBase64Url(secret);
  if (key?.length !== KEY_BYTES) throw new Error("Invalid device set key");
  return crypto.subtle.importKey("raw", key, "AES-GCM", false, ["encrypt", "decrypt"]);
}

export async function seal(secret: string, context: string, value: object): Promise<string> {
  const iv = crypto.getRandomValues(new Uint8Array(IV_BYTES));
  const encrypted = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: text.encode(context) },
    await importKey(secret), text.encode(JSON.stringify(value)));
  const bytes = concatBytes(iv, new Uint8Array(encrypted));
  return encodeBase64Url(bytes);
}

export async function openSeal(secret: string, context: string, sealed: string): Promise<Record<string, unknown> | null> {
  const bytes = decodeBase64Url(sealed);
  if (!bytes || bytes.length <= IV_BYTES + TAG_BYTES) return null;
  try {
    const clear = await crypto.subtle.decrypt({ name: "AES-GCM", iv: bytes.slice(0, IV_BYTES), additionalData: text.encode(context) },
      await importKey(secret), bytes.slice(IV_BYTES));
    const data: unknown = JSON.parse(new TextDecoder().decode(clear));
    return isJsonObject(data) ? data : null;
  } catch {
    console.warn("Device set credential refused");
    return null;
  }
}

export interface PhoneTokens {
  access: string;
  refresh: string;
  clientId: string;
}

function phoneContext(setId: string, phoneId: string): string {
  return JSON.stringify(["phone", setId, phoneId]);
}

export function sealPhone(key: string, setId: string, phoneId: string, tokens: PhoneTokens): Promise<string> {
  return seal(key, phoneContext(setId, phoneId), tokens);
}

export async function openPhone(key: string, setId: string, phoneId: string, sealed: string): Promise<PhoneTokens | null> {
  const data = await openSeal(key, phoneContext(setId, phoneId), sealed);
  if (!data) return null;
  const { access, refresh, clientId } = data;
  return typeof access === "string" && typeof refresh === "string" && typeof clientId === "string"
    ? { access, refresh, clientId } : null;
}
