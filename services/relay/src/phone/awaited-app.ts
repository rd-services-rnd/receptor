import type { AwaitedApp } from "../gateway/gateway-frame.ts";
import { StorageKey } from "../storage/storage-key.ts";
import { isJsonObject } from "../shared/logic.ts";

export const AWAITED_MS = 10 * 60_000;

export function saveAwaitedApp(storage: DurableObjectStorage, app: AwaitedApp, nowMs: number): void {
  storage.kv.put(StorageKey.AwaitedApp, { ...app, untilMs: nowMs + AWAITED_MS });
}

export function takeAwaitedApp(storage: DurableObjectStorage, ref: string, nowMs: number): AwaitedApp | null {
  const stored: unknown = storage.kv.get(StorageKey.AwaitedApp);
  if (!isJsonObject(stored) || stored.ref !== ref) return null;
  storage.kv.delete(StorageKey.AwaitedApp);
  const { name, isCardNeeded, untilMs } = stored;
  if (typeof name !== "string" || typeof untilMs !== "number" || untilMs <= nowMs) return null;
  return { ref, name, isCardNeeded: isCardNeeded === true };
}
