import { ID_RE, isJsonObject, isSameHex } from "../shared/logic.ts";
import { StorageKey } from "../storage/storage-key.ts";
import { hasStoredAuth } from "../storage/stored-auth.ts";

const DISCONNECT_LIFETIME_MS = 90 * 86_400_000;

export function findDisconnect(storage: DurableObjectStorage) {
  const raw = storage.kv.get<unknown>(StorageKey.RetiredDisconnect);
  if (raw === undefined) return null;
  if (!isJsonObject(raw) || typeof raw.id !== "string" || !ID_RE.test(raw.id) || typeof raw.secretHash !== "string" ||
      typeof raw.expiresAtMs !== "number" || !Number.isSafeInteger(raw.expiresAtMs)) {
    throw new Error("Invalid retired disconnect");
  }
  return { id: raw.id, secretHash: raw.secretHash, expiresAtMs: raw.expiresAtMs };
}

export async function retireOwnedPhone(storage: DurableObjectStorage, account: string, nowMs: number) {
  const kv = storage.kv;
  if (kv.get(StorageKey.Owner) !== account) return false;
  const expiresAtMs = nowMs + DISCONNECT_LIFETIME_MS;
  if (kv.get(StorageKey.PendingRevocations)) {
    await storage.setAlarm(expiresAtMs);
    if (kv.get(StorageKey.Owner) !== account) return false;
  }
  const auth = kv.get<unknown>(StorageKey.Auth);
  const id = kv.get<string>(StorageKey.Id);
  const pending = kv.get(StorageKey.PendingRevocations);
  if (pending && id && hasStoredAuth(auth)) {
    kv.put(StorageKey.RetiredDisconnect, { id, secretHash: auth.secretHash, expiresAtMs });
  }
  kv.put(StorageKey.Retired, true);
  for (const key of Object.values(StorageKey)) {
    if (key === StorageKey.Retired || key === StorageKey.RetiredDisconnect || key === StorageKey.PendingRevocations) continue;
    if (key === StorageKey.NarrowSeq && pending) continue;
    kv.delete(key);
  }
  return true;
}

export function canCollectDisconnect(storage: DurableObjectStorage, hash: string, nowMs: number) {
  const disconnect = findDisconnect(storage);
  if (!disconnect || nowMs >= disconnect.expiresAtMs) return false;
  return isSameHex(hash, disconnect.secretHash);
}

export function expireDisconnect(storage: DurableObjectStorage, nowMs: number): boolean {
  const record = findDisconnect(storage);
  if (!record || nowMs < record.expiresAtMs) return false;
  storage.kv.delete(StorageKey.PendingRevocations);
  storage.kv.delete(StorageKey.NarrowSeq);
  storage.kv.delete(StorageKey.RetiredDisconnect);
  return true;
}
