import { toCounted } from "../controls/plain-list.ts";

const SECOND_MS = 1_000;
const MINUTE_MS = 60 * SECOND_MS;
const HOUR_MS = 60 * MINUTE_MS;
export const DAY_MS = 24 * HOUR_MS;
const NOW_LIMIT_MS = 45 * SECOND_MS;
const RELATIVE_DAYS_MAX = 7;
const JUST_NOW = "Just now";

export interface TimeStyle {
  timeZone: string;
}

export function toDateText(atMs: number, nowMs: number, { timeZone }: TimeStyle): string {
  const year = new Intl.DateTimeFormat("en-GB", { year: "numeric", timeZone });
  const isSameYear = year.format(atMs) === year.format(nowMs);
  return new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: isSameYear ? undefined : "numeric", timeZone }).format(atMs);
}

export function toPastText(atMs: number, nowMs: number, style: TimeStyle): string {
  const agoMs = Math.max(0, nowMs - atMs);
  if (agoMs < NOW_LIMIT_MS) return JUST_NOW;
  if (agoMs < HOUR_MS) return `${Math.max(1, Math.floor(agoMs / MINUTE_MS))} min ago`;
  if (agoMs < DAY_MS) return `${Math.floor(agoMs / HOUR_MS)} h ago`;
  if (agoMs < RELATIVE_DAYS_MAX * DAY_MS) return `${toCounted(Math.floor(agoMs / DAY_MS), "day")} ago`;
  return toDateText(atMs, nowMs, style);
}

export function toPastPhrase(atMs: number, nowMs: number, style: TimeStyle): string {
  const text = toPastText(atMs, nowMs, style);
  return text === JUST_NOW ? text.toLowerCase() : text;
}

export function toFutureText(atMs: number, nowMs: number): string {
  const leftMs = Math.max(0, atMs - nowMs);
  if (leftMs < HOUR_MS) return `in ${Math.max(1, Math.ceil(leftMs / MINUTE_MS))} min`;
  if (leftMs < DAY_MS) return `in ${Math.round(leftMs / HOUR_MS)} h`;
  return `in ${toCounted(Math.round(leftMs / DAY_MS), "day")}`;
}

export function toClockText(atMs: number, { timeZone }: TimeStyle): string {
  return new Intl.DateTimeFormat("en-GB", { hour: "2-digit", minute: "2-digit", timeZone }).format(atMs);
}

export function toDateClockText(atMs: number, nowMs: number, style: TimeStyle): string {
  const day = toDateText(atMs, nowMs, style);
  return day === toDateText(nowMs, nowMs, style) ? `Today ${toClockText(atMs, style)}` : `${day} ${toClockText(atMs, style)}`;
}

export function toDateClockPhrase(atMs: number, nowMs: number, style: TimeStyle): string {
  return toDateClockText(atMs, nowMs, style).replace(/^Today /, "today ");
}

export function toFullText(atMs: number, { timeZone }: TimeStyle): string {
  return new Intl.DateTimeFormat("en-GB", {
    weekday: "long", day: "numeric", month: "long", year: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit", timeZone, timeZoneName: "short",
  }).format(atMs);
}

export function toResetText(atMs: number, nowMs: number, style: TimeStyle): string {
  const at = atMs - nowMs <= DAY_MS ? `at ${toClockText(atMs, style)}` : `on ${toDateText(atMs, nowMs, style)}`;
  return `Resets ${at}, ${toFutureText(atMs, nowMs)}`;
}

export function getViewerTimeZone(): string {
  return new Intl.DateTimeFormat().resolvedOptions().timeZone;
}
