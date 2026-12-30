import { isJsonObject } from "../shared/logic.ts";

const MINUTE_MS = 60_000;
const DAY_MS = 86_400_000;
export const GRANT_LIFETIME_MS = 30 * DAY_MS;

export enum SetPhase {
  SigningIn = "signing_in",
  SignedIn = "signed_in",
  Waiting = "waiting",
  SignedOut = "signed_out",
  Ending = "ending",
}

const PHASE_LIMIT_MS: Record<SetPhase, number> = {
  [SetPhase.SigningIn]: 20 * MINUTE_MS,
  [SetPhase.SignedIn]: GRANT_LIFETIME_MS,
  [SetPhase.Waiting]: DAY_MS,
  [SetPhase.SignedOut]: 30 * DAY_MS,
  [SetPhase.Ending]: MINUTE_MS,
};

export interface DayCalls {
  date: string;
  count: number;
}

export interface SetRecord {
  phase: SetPhase;
  phaseEndsAtMs: number;
  clientId: string;
  appName: string | null;
  signedInAtMs: number | null;
  lastUsedAtMs: number | null;
  dayCalls: DayCalls | null;
}

const PHASES: ReadonlySet<string> = new Set(Object.values(SetPhase));

export function buildSetRecord(clientId: string, nowMs: number): SetRecord {
  const phase = SetPhase.SigningIn;
  return {
    phase, phaseEndsAtMs: nowMs + PHASE_LIMIT_MS[phase], clientId, appName: null, signedInAtMs: null, lastUsedAtMs: null, dayCalls: null,
  };
}

export function isPhaseOver({ phase, phaseEndsAtMs }: SetRecord, nowMs: number): boolean {
  return phase !== SetPhase.Ending && nowMs >= phaseEndsAtMs;
}

export function toPhase(record: SetRecord, phase: SetPhase, nowMs: number): SetRecord {
  return { ...record, phase, phaseEndsAtMs: nowMs + PHASE_LIMIT_MS[phase] };
}

export function addSignIn(record: SetRecord, nowMs: number): SetRecord {
  return { ...record, signedInAtMs: nowMs };
}

export function addCall(record: SetRecord, date: string, nowMs: number): SetRecord {
  const count = record.dayCalls?.date === date ? record.dayCalls.count + 1 : 1;
  return { ...record, lastUsedAtMs: nowMs, dayCalls: { date, count } };
}

export interface PhoneFacts {
  client: string | null;
  signedInAtMs: number | null;
  lastUsedAtMs: number | null;
}

export function addPhoneFacts(record: SetRecord, { client, signedInAtMs, lastUsedAtMs }: PhoneFacts, nowMs: number): SetRecord {
  return {
    ...record,
    appName: client ?? record.appName,
    signedInAtMs: record.signedInAtMs ?? toLater(null, signedInAtMs, nowMs),
    lastUsedAtMs: toLater(record.lastUsedAtMs, lastUsedAtMs, nowMs),
  };
}

function toLater(knownMs: number | null, reportedMs: number | null, nowMs: number): number | null {
  if (reportedMs === null) return knownMs;
  return Math.max(knownMs ?? 0, Math.min(reportedMs, nowMs));
}

export function parseSetRecord(value: unknown): SetRecord {
  if (!isJsonObject(value) || typeof value.phase !== "string" || !PHASES.has(value.phase) || !isTime(value.phaseEndsAtMs)
    || typeof value.clientId !== "string" || !isTextOrNull(value.appName) || !isTimeOrNull(value.signedInAtMs) || !isTimeOrNull(value.lastUsedAtMs)
    || !isDayCallsOrNull(value.dayCalls)) throw new Error("Unreadable agent connection");
  const { phaseEndsAtMs, clientId, appName, signedInAtMs, lastUsedAtMs, dayCalls } = value;
  return { phase: value.phase as SetPhase, phaseEndsAtMs, clientId, appName, signedInAtMs, lastUsedAtMs, dayCalls };
}

function isTime(value: unknown): value is number {
  return Number.isSafeInteger(value);
}

function isTimeOrNull(value: unknown): value is number | null {
  return value === null || isTime(value);
}

function isTextOrNull(value: unknown): value is string | null {
  return value === null || typeof value === "string";
}

function isDayCallsOrNull(value: unknown): value is DayCalls | null {
  return value === null || (isJsonObject(value) && typeof value.date === "string" && isTime(value.count));
}
