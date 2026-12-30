import { isJsonObject, isSameHex } from "../shared/logic.ts";

export function hasStoredAuth(raw: unknown): raw is { secretHash: string } {
  return isJsonObject(raw) && typeof raw.secretHash === "string";
}

export function matchesStoredAuth(raw: unknown, hash: string): boolean {
  return hasStoredAuth(raw) && isSameHex(hash, raw.secretHash);
}

export function findStoredAuthTime(raw: unknown): number {
  return isJsonObject(raw) && typeof raw.created === "number" ? raw.created : 0;
}
