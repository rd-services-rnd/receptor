import { toUtcDate, toUtcMonth, type UsageCounts } from "./meter.ts";

export interface FairUseLimits {
  requestsPerDay: number;
  bytesPerMonth: number;
}

export const BYTES_PER_GB = 1_000_000_000;

export const FAIR_USE: FairUseLimits = {
  requestsPerDay: 500,
  bytesPerMonth: BYTES_PER_GB,
};

export enum FairUseLimit {
  RequestsPerDay = "requests-per-day",
  BytesPerMonth = "bytes-per-month",
}

export type LimitState =
  | { kind: "within" }
  | { kind: "over"; limit: FairUseLimit; used: number; allowed: number; retryAfterSeconds: number; period: string };

export const FILE_LINK_REQUESTS_PER_DAY = 500;
export const FILE_LINK_NOT_FOUND_STATUS = 404;

export function isFileLinkAnswerCounted(status: number): boolean {
  return status !== FILE_LINK_NOT_FOUND_STATUS;
}

type FileLinkLimitState = { kind: "within" } | { kind: "over"; retryAfterSeconds: number };

export function toLimitState(day: UsageCounts, month: UsageCounts, nowMs: number, limits: FairUseLimits): LimitState {
  const monthly = toMonthlyLimitState(month, nowMs, limits);
  if (monthly.kind === "over") return monthly;
  if (day.requests >= limits.requestsPerDay) return over(FairUseLimit.RequestsPerDay, day.requests, limits.requestsPerDay, toNextDayMs(nowMs) - nowMs, toUtcDate(nowMs));
  return { kind: "within" };
}

export function toMonthlyLimitState(month: UsageCounts, nowMs: number, limits: FairUseLimits): LimitState {
  if (month.bytes < limits.bytesPerMonth) return { kind: "within" };
  return over(FairUseLimit.BytesPerMonth, month.bytes, limits.bytesPerMonth, toNextMonthMs(nowMs) - nowMs, toUtcMonth(nowMs));
}

export function toFileLinkLimitState(requestsToday: number, nowMs: number): FileLinkLimitState {
  if (requestsToday < FILE_LINK_REQUESTS_PER_DAY) return { kind: "within" };
  return { kind: "over", retryAfterSeconds: toRetryAfterSeconds(toNextDayMs(nowMs) - nowMs) };
}

export function toNextDayMs(nowMs: number): number {
  const now = new Date(nowMs);
  return Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + 1);
}

export function toNextMonthMs(nowMs: number): number {
  const now = new Date(nowMs);
  return Date.UTC(now.getUTCFullYear(), now.getUTCMonth() + 1);
}

function toRetryAfterSeconds(untilResetMs: number): number {
  return Math.max(1, Math.ceil(untilResetMs / 1000));
}

function over(limit: FairUseLimit, used: number, allowed: number, untilResetMs: number, period: string): LimitState {
  return { kind: "over", limit, used, allowed, retryAfterSeconds: toRetryAfterSeconds(untilResetMs), period };
}

export function buildLimitLine(hit: Extract<LimitState, { kind: "over" }>): string {
  return JSON.stringify({ t: "limit", limit: hit.limit, used: hit.used, allowed: hit.allowed, resetsInSeconds: hit.retryAfterSeconds });
}

export function buildLimitNoticeKey(hit: Extract<LimitState, { kind: "over" }>): string {
  return `${hit.limit}:${hit.period}`;
}
