const ECDSA_P256 = { name: "ECDSA", namedCurve: "P-256" } as const;
const ECDSA_SHA256 = { name: "ECDSA", hash: "SHA-256" } as const;
const P256_ORDER = 0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551n;

export interface NarrowTestKeys {
  privateKeyText: string;
  publicKey: CryptoKey;
}

export async function makeNarrowTestKeys(): Promise<NarrowTestKeys> {
  const pair = await crypto.subtle.generateKey(ECDSA_P256, true, ["sign", "verify"]) as CryptoKeyPair;
  const pkcs8 = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  return { privateKeyText: Buffer.from(pkcs8).toString("base64"), publicKey: pair.publicKey };
}

export function importNarrowTestPublicKey(spkiText: string): Promise<CryptoKey> {
  return crypto.subtle.importKey("spki", Buffer.from(spkiText, "base64"), ECDSA_P256, true, ["verify"]);
}

export async function isSignedBy(publicKey: CryptoKey, signature: string, statement: Uint8Array): Promise<boolean> {
  return crypto.subtle.verify(ECDSA_SHA256, publicKey, Buffer.from(signature, "base64url"), statement);
}

export function readS(signature: string): bigint {
  return BigInt(`0x${Buffer.from(signature, "base64url").subarray(32).toString("hex")}`);
}

export function isLowS(signature: string): boolean {
  return readS(signature) <= P256_ORDER / 2n;
}

export function toHighS(signature: string): string {
  const raw = Buffer.from(signature, "base64url");
  const s = P256_ORDER - readS(signature);
  return Buffer.concat([raw.subarray(0, 32), Buffer.from(s.toString(16).padStart(64, "0"), "hex")]).toString("base64url");
}
