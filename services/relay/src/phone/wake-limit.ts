import { isJsonObject, toCount } from "../shared/logic.ts";
import { WakeKind } from "./push-token.ts";

export const WAKE_DEBOUNCE_MS = 5_000;
export const ACTIVITY_STARTS_PER_HOUR = 20;
export const CARD_STARTS_PER_HOUR = 10;
export const SILENT_PUSHES_PER_WINDOW = 60;
export const SILENT_PUSH_WINDOW_MS = 60 * 60_000;
export const ALERT_PUSH_INTERVAL_MS = 60 * 60_000;
export const APNS_BACK_OFF_MS = 15 * 60_000;

export enum WakePushDecision {
  Send = "send",
  AlreadySent = "already-sent",
  Limited = "limited",
}

export interface PushWakeState {
  lastBackgroundMs: number | null;
  lastAlertMs: number | null;
  silentWindowStartMs: number | null;
  silentWindowPushes: number;
  blockedUntilMs: number | null;
}

export function parseStoredPushWake(value: unknown): PushWakeState {
  const stored = isJsonObject(value) ? value : {};
  return {
    lastBackgroundMs: toCount(stored.lastBackgroundMs),
    lastAlertMs: toCount(stored.lastAlertMs),
    silentWindowStartMs: toCount(stored.silentWindowStartMs),
    silentWindowPushes: toCount(stored.silentWindowPushes) ?? 0,
    blockedUntilMs: toCount(stored.blockedUntilMs),
  };
}

export function decideWakePush(state: PushWakeState, kind: WakeKind.Background | WakeKind.Alert, nowMs: number): WakePushDecision {
  if (state.blockedUntilMs !== null && nowMs < state.blockedUntilMs) return WakePushDecision.Limited;
  if (kind === WakeKind.Alert) {
    return isWithin(state.lastAlertMs, ALERT_PUSH_INTERVAL_MS, nowMs) ? WakePushDecision.Limited : WakePushDecision.Send;
  }
  if (isWithin(state.lastBackgroundMs, WAKE_DEBOUNCE_MS, nowMs)) return WakePushDecision.AlreadySent;
  const isWindowFull = isSilentWindowOpen(state, nowMs) && state.silentWindowPushes >= SILENT_PUSHES_PER_WINDOW;
  return isWindowFull ? WakePushDecision.Limited : WakePushDecision.Send;
}

export function recordWakePushSent(state: PushWakeState, kind: WakeKind.Background | WakeKind.Alert, nowMs: number): PushWakeState {
  if (kind === WakeKind.Alert) return { ...state, lastAlertMs: nowMs };
  const isOpen = isSilentWindowOpen(state, nowMs);
  return {
    ...state,
    lastBackgroundMs: nowMs,
    silentWindowStartMs: isOpen ? state.silentWindowStartMs : nowMs,
    silentWindowPushes: isOpen ? state.silentWindowPushes + 1 : 1,
  };
}

export function recordApnsThrottled(state: PushWakeState, nowMs: number): PushWakeState {
  return { ...state, blockedUntilMs: nowMs + APNS_BACK_OFF_MS };
}

export function clearSilentDebounce(state: PushWakeState): PushWakeState {
  return { ...state, lastBackgroundMs: null };
}

function isSilentWindowOpen(state: PushWakeState, nowMs: number): boolean {
  return isWithin(state.silentWindowStartMs, SILENT_PUSH_WINDOW_MS, nowMs);
}

function isWithin(sinceMs: number | null, durationMs: number, nowMs: number): boolean {
  return sinceMs !== null && nowMs - sinceMs < durationMs;
}

export function parseActivityLimit(value: unknown, nowMs: number) {
  const stored = isJsonObject(value) ? value : {};
  const starts: number[] = Array.isArray(stored.starts)
    ? stored.starts.filter(at => typeof at === "number" && isWithin(at, SILENT_PUSH_WINDOW_MS, nowMs))
    : [];
  const blockedUntilMs = toCount(stored.blockedUntilMs) ?? 0;
  return { starts, blockedUntilMs };
}
