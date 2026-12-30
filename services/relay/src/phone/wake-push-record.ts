import { isJsonObject } from "../shared/json-object.ts";

export enum WakePushOutcome {
  Sent = "sent",
  NoAnswer = "no_answer",
  AlreadySent = "already_sent",
  Limited = "limited",
}

export interface WakePushRecord {
  outcome: WakePushOutcome;
  atMs: number;
  apnsStatus: number | null;
  apnsReason: string | null;
  apnsUniqueId: string | null;
}

export interface CallWakePushes {
  liveactivity?: WakePushRecord;
  background: WakePushRecord | null;
  alert: WakePushRecord | null;
}

export const NO_WAKE_PUSHES: CallWakePushes = { background: null, alert: null };

export function buildWakePushRecord(outcome: WakePushOutcome, atMs: number): WakePushRecord {
  return { outcome, atMs, apnsStatus: null, apnsReason: null, apnsUniqueId: null };
}

export function parseCallWakePushes(value: unknown): CallWakePushes {
  const stored = isJsonObject(value) ? value : {};
  const liveactivity = parseWakePushRecord(stored.liveactivity);
  return { ...(liveactivity && { liveactivity }), background: parseWakePushRecord(stored.background), alert: parseWakePushRecord(stored.alert) };
}

function parseWakePushRecord(value: unknown): WakePushRecord | null {
  if (!isJsonObject(value) || typeof value.atMs !== "number") return null;
  const outcome = Object.values(WakePushOutcome).find((known) => known === value.outcome);
  if (outcome === undefined) return null;
  return {
    outcome,
    atMs: value.atMs,
    apnsStatus: typeof value.apnsStatus === "number" ? value.apnsStatus : null,
    apnsReason: typeof value.apnsReason === "string" ? value.apnsReason : null,
    apnsUniqueId: typeof value.apnsUniqueId === "string" ? value.apnsUniqueId : null,
  };
}
