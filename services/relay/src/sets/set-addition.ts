import { decodeBase64Url, encodeBase64Url } from "../shared/logic.ts";
import { openSeal, seal } from "./set-seal.ts";

const CURVE = { name: "ECDH", namedCurve: "P-256" };
const KEY_BITS = 256;

async function exportPublic(pair: CryptoKeyPair) {
  return encodeBase64Url(new Uint8Array(await crypto.subtle.exportKey("raw", pair.publicKey) as ArrayBuffer));
}

async function derive(privateKey: CryptoKey, encoded: string) {
  const bytes = decodeBase64Url(encoded);
  if (!bytes) throw new Error("Invalid device approval key");
  const publicKey = await crypto.subtle.importKey("raw", bytes, CURVE, false, []);
  const algorithm = { name: CURVE.name, public: publicKey };
  const shared = await crypto.subtle.deriveBits(algorithm, privateKey, KEY_BITS);
  return encodeBase64Url(new Uint8Array(await crypto.subtle.digest("SHA-256", shared)));
}

export async function createApprovalKeys(key: string, id: string) {
  const pair = await crypto.subtle.generateKey(CURVE, true, ["deriveBits"]) as CryptoKeyPair;
  const encoded = encodeBase64Url(new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey) as ArrayBuffer));
  return { publicKey: await exportPublic(pair), locked: await seal(key, "approval/" + id, { encoded }) };
}

export async function createAddition(publicKey: string) {
  const pair = await crypto.subtle.generateKey(CURVE, true, ["deriveBits"]) as CryptoKeyPair;
  return { key: await derive(pair.privateKey, publicKey), sender: await exportPublic(pair) };
}

export async function openAddition(key: string, id: string, locked: string, sender: string) {
  const data = await openSeal(key, "approval/" + id, locked);
  const bytes = typeof data?.encoded === "string" && decodeBase64Url(data.encoded);
  if (!bytes) return null;
  return derive(await crypto.subtle.importKey("pkcs8", bytes, CURVE, false, ["deriveBits"]), sender);
}
