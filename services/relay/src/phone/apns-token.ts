import { importEs256Key, signEs256Jwt } from "../shared/es256.ts";

export const APNS_TOKEN_TTL_MS = 50 * 60_000;

export interface ApnsToken {
  token: string;
  issuedAtMs: number;
}

export function isFreshApnsToken(token: ApnsToken, nowMs: number): boolean {
  return nowMs - token.issuedAtMs < APNS_TOKEN_TTL_MS;
}

export async function importApnsSigningKey(bytes: Uint8Array): Promise<CryptoKey | null> {
  try {
    return await importEs256Key(bytes);
  } catch {
    console.warn("APNs signing key unreadable");
    return null;
  }
}

export function signApnsJwt(key: CryptoKey, teamId: string, keyId: string, nowMs: number): Promise<string> {
  return signEs256Jwt(key, keyId, { iss: teamId, iat: Math.floor(nowMs / 1000) });
}
