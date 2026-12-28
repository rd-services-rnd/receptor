import { StorageKey } from "../storage/storage-key.ts";
import { findNextExpiryMs, parseStoredConnectionRecords } from "./connection-records.ts";
import { toTime } from "../shared/logic.ts";
import { expireDisconnect, findDisconnect } from "./retired-disconnect.ts";

export async function armPhoneAlarm(storage: DurableObjectStorage): Promise<void> {
  const deadlines = [
    findDisconnect(storage)?.expiresAtMs ?? null,
    findNextExpiryMs(parseStoredConnectionRecords(storage.kv.get<unknown>(StorageKey.ConnectionRecords))),
    toTime(storage.kv.get<unknown>(StorageKey.ConnectionCheckDue)),
  ].filter((deadlineMs) => deadlineMs !== null);
  if (deadlines.length > 0) await storage.setAlarm(Math.min(...deadlines));
}

export async function expireAndRearm(storage: DurableObjectStorage, log: { removeExpired(): void }, nowMs: number): Promise<boolean> {
  log.removeExpired();
  const isDisconnectExpired = expireDisconnect(storage, nowMs);
  await armPhoneAlarm(storage);
  return isDisconnectExpired;
}
