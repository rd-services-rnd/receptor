import { GatewayPurpose } from "../gateway/gateway-purpose.ts";
import { isJsonObject } from "../shared/json-object.ts";
import type { CallWakePushes } from "./wake-push-record.ts";

export enum CallEnd {
  Answered = "answered",
  Failed = "failed",
  Timeout = "timeout",
  Silent = "silent",
  Closed = "closed",
  Offline = "offline",
  WakeTimeout = "wake_timeout",
  CallerLeft = "caller_left",
  OverLimit = "over_limit",
}

export enum PhoneSocketEnd {
  Replaced = "replaced",
  Silent = "silent",
  Lost = "lost",
}

export enum TimeBand {
  UnderSecond = "under_1s",
  UnderFiveSeconds = "1s_5s",
  UnderTwentySeconds = "5s_20s",
  UnderMinute = "20s_1m",
  UnderFiveMinutes = "1m_5m",
  UnderHour = "5m_1h",
  UnderDay = "1h_1d",
  DayOrMore = "over_1d",
}

export interface EndedCall {
  id: string;
  purpose: GatewayPurpose;
  end: CallEnd;
  startedAtMs: number;
  isSent: boolean;
  isWoken: boolean;
  firstFrameAtMs: number | null;
  lastFrameAtMs: number | null;
  socketOpenedAtMs: number | null;
  wakePushes: CallWakePushes;
}

export interface CallRecord {
  kind: "call";
  id: string;
  atMs: number;
  purpose: GatewayPurpose;
  end: CallEnd;
  isSent: boolean;
  isWoken: boolean;
  firstFrame: TimeBand | null;
  total: TimeBand;
  phoneGap: TimeBand | null;
  socketAge: TimeBand | null;
  wakePushes?: CallWakePushes;
}

export interface PhoneSocketRecord {
  kind: "socket";
  atMs: number;
  openedAtMs: number | null;
  end: PhoneSocketEnd;
  closeCode: number | null;
  lasted: TimeBand | null;
}

export type ConnectionRecord = CallRecord | PhoneSocketRecord;

export const RECORD_LIFETIME_MS = 7 * 86_400_000;
export const SLOW_ANSWER_MS = 20_000;
export const CALL_RECORDS_MAX = 40;
export const FILE_LINK_RECORDS_MAX = 10;
export const SOCKET_RECORDS_MAX = 24;

const BAND_LIMITS_MS: readonly (readonly [number, TimeBand])[] = [
  [1_000, TimeBand.UnderSecond],
  [5_000, TimeBand.UnderFiveSeconds],
  [20_000, TimeBand.UnderTwentySeconds],
  [60_000, TimeBand.UnderMinute],
  [5 * 60_000, TimeBand.UnderFiveMinutes],
  [60 * 60_000, TimeBand.UnderHour],
  [86_400_000, TimeBand.UnderDay],
];

export enum RelayEnd {
  End = "end",
  Failed = "failed",
  Timeout = "timeout",
  Closed = "closed",
  Offline = "offline",
  NotSent = "not-sent",
  WakeTimeout = "wake-timeout",
  CallerLeft = "caller-left",
}

const CALL_END_BY_RELAY_END: Record<string, CallEnd | undefined> = {
  [RelayEnd.End]: CallEnd.Answered,
  [RelayEnd.Failed]: CallEnd.Failed,
  [RelayEnd.Timeout]: CallEnd.Timeout,
  [RelayEnd.WakeTimeout]: CallEnd.WakeTimeout,
  [RelayEnd.CallerLeft]: CallEnd.CallerLeft,
};

export function toCallEnd(closeReason: string): CallEnd {
  return CALL_END_BY_RELAY_END[closeReason] ?? CallEnd.Closed;
}

const LISTED_PURPOSES: ReadonlySet<GatewayPurpose> = new Set([GatewayPurpose.DeviceSet, GatewayPurpose.FileLink, GatewayPurpose.Narrow]);

export function toTimeBand(ms: number): TimeBand {
  return BAND_LIMITS_MS.find(([limitMs]) => ms < limitMs)?.[1] ?? TimeBand.DayOrMore;
}

function toBandBetween(fromMs: number | null, toMs: number | null): TimeBand | null {
  return fromMs === null || toMs === null ? null : toTimeBand(Math.max(0, toMs - fromMs));
}

export function isListedCall(call: EndedCall): boolean {
  if (!LISTED_PURPOSES.has(call.purpose)) return false;
  return call.end !== CallEnd.Answered || (call.firstFrameAtMs !== null && call.firstFrameAtMs - call.startedAtMs > SLOW_ANSWER_MS);
}

export function toCallRecord(call: EndedCall, nowMs: number): CallRecord {
  return {
    kind: "call",
    id: call.id,
    atMs: call.startedAtMs,
    purpose: call.purpose,
    end: call.end,
    isSent: call.isSent,
    isWoken: call.isWoken,
    firstFrame: toBandBetween(call.startedAtMs, call.firstFrameAtMs),
    total: toTimeBand(Math.max(0, nowMs - call.startedAtMs)),
    phoneGap: toBandBetween(call.lastFrameAtMs, nowMs),
    socketAge: toBandBetween(call.socketOpenedAtMs, call.startedAtMs),
    ...(call.isWoken && { wakePushes: call.wakePushes }),
  };
}

export function buildSocketRecord(openedAtMs: number | null, end: PhoneSocketEnd, closeCode: number | null, nowMs: number): PhoneSocketRecord {
  return { kind: "socket", atMs: nowMs, openedAtMs, end, closeCode, lasted: toBandBetween(openedAtMs, nowMs) };
}

export function addConnectionRecord(records: readonly ConnectionRecord[], added: ConnectionRecord): ConnectionRecord[] {
  const max = findRecordsMax(added);
  const surplus = records.filter((record) => findRecordsMax(record) === max).slice(0, -(max - 1));
  return [...records.filter((record) => !surplus.includes(record)), added];
}

function findRecordsMax(record: ConnectionRecord): number {
  if (record.kind === "socket") return SOCKET_RECORDS_MAX;
  return record.purpose === GatewayPurpose.FileLink ? FILE_LINK_RECORDS_MAX : CALL_RECORDS_MAX;
}

export function listUnexpiredRecords(records: readonly ConnectionRecord[], nowMs: number): ConnectionRecord[] {
  return records.filter((record) => nowMs < record.atMs + RECORD_LIFETIME_MS);
}

export function findNextExpiryMs(records: readonly ConnectionRecord[]): number | null {
  return records.length === 0 ? null : Math.min(...records.map((record) => record.atMs)) + RECORD_LIFETIME_MS;
}

export function parseStoredConnectionRecords(value: unknown): ConnectionRecord[] {
  return Array.isArray(value) ? value.filter(isConnectionRecord) : [];
}

function isConnectionRecord(value: unknown): value is ConnectionRecord {
  if (!isJsonObject(value) || !Number.isSafeInteger(value.atMs)) return false;
  if (value.kind === "socket") return Object.values(PhoneSocketEnd).some((end) => end === value.end);
  return value.kind === "call" && Object.values(CallEnd).some((end) => end === value.end) && Object.values(GatewayPurpose).some((purpose) => purpose === value.purpose);
}
