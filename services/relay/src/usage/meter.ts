import { isJsonObject } from "../shared/json-object.ts";

export interface UsageCounts {
  requests: number;
  bytes: number;
  durationMs: number;
}

export const USAGE_RETENTION_DAYS = 90;
export const USAGE_FLUSH_BYTES = 64 * 1024;
export enum UsageKey {
  Prefix = "usage-",
  Day = "usage-day:",
  Month = "usage-month:",
  FileLinkDay = "usage-file-link-day:",
}

const DAY_MS = 86_400_000;
const DAY_KEY = new RegExp(`^(?:${UsageKey.Day}|${UsageKey.FileLinkDay})(\\d{4})-(\\d{2})-(\\d{2})$`);
const MONTH_KEY = new RegExp(`^${UsageKey.Month}(\\d{4})-(\\d{2})$`);

export const NO_USAGE: UsageCounts = { requests: 0, bytes: 0, durationMs: 0 };

export function toUtcDate(nowMs: number): string {
  return new Date(nowMs).toISOString().slice(0, 10);
}

export function toUtcMonth(nowMs: number): string {
  return new Date(nowMs).toISOString().slice(0, 7);
}

export function toDayKey(nowMs: number): string {
  return UsageKey.Day + toUtcDate(nowMs);
}

export function toMonthKey(nowMs: number): string {
  return UsageKey.Month + toUtcMonth(nowMs);
}

export function toFileLinkDayKey(nowMs: number): string {
  return UsageKey.FileLinkDay + toUtcDate(nowMs);
}

export function parseUsage(value: unknown): UsageCounts {
  if (!isJsonObject(value)) return NO_USAGE;
  return { requests: toCount(value.requests), bytes: toCount(value.bytes), durationMs: toCount(value.durationMs) };
}

export function toCount(value: unknown): number {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ? value : 0;
}

export function addUsage(stored: UsageCounts, add: UsageCounts): UsageCounts {
  return { requests: stored.requests + add.requests, bytes: stored.bytes + add.bytes, durationMs: stored.durationMs + add.durationMs };
}

export function planUsageExpiry(keys: Iterable<string>, nowMs: number) {
  const expired: string[] = [];
  let nextMs: number | undefined;
  for (const key of keys) {
    if (!key.startsWith(UsageKey.Prefix)) continue;
    const expiresAtMs = bucketEndMs(key) + USAGE_RETENTION_DAYS * DAY_MS;
    if (expiresAtMs <= nowMs) expired.push(key);
    else if (nextMs === undefined || expiresAtMs < nextMs) nextMs = expiresAtMs;
  }
  return { expired, nextMs };
}

function bucketEndMs(key: string): number {
  const day = DAY_KEY.exec(key);
  if (day) return Date.UTC(+day[1], +day[2] - 1, +day[3]) + DAY_MS;
  const month = MONTH_KEY.exec(key);
  return month ? Date.UTC(+month[1], +month[2]) : -Infinity;
}
