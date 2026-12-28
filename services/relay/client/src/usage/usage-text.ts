import type { Overview, Usage } from "../../../src/api/owner-api.ts";
import { BYTES_PER_GB } from "../../../src/usage/limits.ts";
import { type TimeStyle, toDateText, toClockText, DAY_MS } from "../time/time-text.ts";
import { toCountText } from "../controls/plain-list.ts";

const SIZE = new Intl.NumberFormat("en-GB", { maximumFractionDigits: 2, roundingMode: "floor" } as Intl.NumberFormatOptions);
const SMALLEST_SHOWN_GB = 0.01;

export function toGigabytes(bytes: number): string {
  const size = bytes / BYTES_PER_GB;
  return size > 0 && size < SMALLEST_SHOWN_GB ? `<${SIZE.format(SMALLEST_SHOWN_GB)}` : SIZE.format(size);
}

export interface Meter {
  used: number;
  limit: number | null;
  usedText: string;
  limitText: string;
  resetAtMs: number;
}

export function toCallsMeter({ callsToday, callsResetAtMs, limits }: Usage): Meter {
  return {
    used: callsToday, limit: limits?.callsPerDay ?? null, resetAtMs: callsResetAtMs,
    usedText: toCountText(callsToday), limitText: limits === null ? "No daily limit" : `of ${toCountText(limits.callsPerDay)}`,
  };
}

export function toDataMeter({ bytesThisMonth, bytesResetAtMs, limits }: Usage): Meter {
  return {
    used: bytesThisMonth, limit: limits?.bytesPerMonth ?? null, resetAtMs: bytesResetAtMs,
    usedText: `${toGigabytes(bytesThisMonth)} GB`, limitText: limits === null ? "No monthly limit" : `of ${toGigabytes(limits.bytesPerMonth)} GB`,
  };
}

export interface LimitNotice {
  title: string;
  text: string;
}

export function findLimitNotice({ usage }: Pick<Overview, "usage">, nowMs: number, style: TimeStyle): LimitNotice | null {
  const { limits } = usage;
  if (limits === null) return null;
  if (usage.bytesThisMonth >= limits.bytesPerMonth) return { title: "This month's data is used up", text: `Agents can't use your phones until ${toMomentText(usage.bytesResetAtMs, nowMs, style)}.` };
  if (usage.callsToday >= limits.callsPerDay) return { title: "Today's calls are used up", text: `Agents can't use your phones until ${toMomentText(usage.callsResetAtMs, nowMs, style)}.` };
  return null;
}

function toMomentText(atMs: number, nowMs: number, style: TimeStyle): string {
  const isToday = toDateText(atMs, nowMs, style) === toDateText(nowMs, nowMs, style);
  if (isToday) return toClockText(atMs, style);
  return atMs - nowMs < DAY_MS ? `${toClockText(atMs, style)} tomorrow` : `${toDateText(atMs, nowMs, style)}, ${toClockText(atMs, style)}`;
}
