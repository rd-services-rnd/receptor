import { encodeBase64Url } from "./logic.ts";

const ECDSA_P256 = { name: "ECDSA", namedCurve: "P-256" } as const;
const ECDSA_SHA256 = { name: "ECDSA", hash: "SHA-256" } as const;
const encoder = new TextEncoder();

export function decodePkcs8Base64(privateKey: string): Uint8Array | null {
  const trimmed = privateKey.trim();
  let body = trimmed;
  if (trimmed.includes("-----")) {
    const match = /^-----BEGIN PRIVATE KEY-----([\s\S]*?)-----END PRIVATE KEY-----$/.exec(trimmed);
    if (!match) return null;
    body = match[1];
  }
  const compact = body.replace(/\s+/g, "");
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(compact)) return null;
  try {
    const binary = atob(compact);
    return Uint8Array.from(binary, (c) => c.charCodeAt(0));
  } catch {
    return null;
  }
}

export function importEs256Key(pkcs8: Uint8Array): Promise<CryptoKey> {
  return crypto.subtle.importKey("pkcs8", pkcs8, ECDSA_P256, false, ["sign"]);
}

export async function signEs256Jwt(key: CryptoKey, keyId: string, claims: Record<string, string | number>): Promise<string> {
  const header = encodeBase64Url(encoder.encode(JSON.stringify({ alg: "ES256", kid: keyId })));
  const payload = encodeBase64Url(encoder.encode(JSON.stringify(claims)));
  const signingInput = `${header}.${payload}`;
  const signature = new Uint8Array(await crypto.subtle.sign(ECDSA_SHA256, key, encoder.encode(signingInput)));
  return `${signingInput}.${encodeBase64Url(signature)}`;
}
