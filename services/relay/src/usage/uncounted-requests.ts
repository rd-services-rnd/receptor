export const UNCOUNTED_WINDOW_SECONDS = 60;

export enum UncountedRequest {
  OwnerRead = "owner-read",
  Handshake = "handshake",
  SignIn = "sign-in",
  PhoneAddition = "phone-addition",
}

export const UNCOUNTED_PER_MINUTE: Record<UncountedRequest, number> = {
  [UncountedRequest.OwnerRead]: 120,
  [UncountedRequest.Handshake]: 600,
  [UncountedRequest.SignIn]: 600,
  [UncountedRequest.PhoneAddition]: 60,
};

export interface MinuteCount {
  windowStartMs: number;
  count: number;
}

export function addToMinute(minute: MinuteCount | undefined, nowMs: number): MinuteCount {
  const isCurrent = minute !== undefined && nowMs - minute.windowStartMs < UNCOUNTED_WINDOW_SECONDS * 1000;
  return isCurrent ? { ...minute, count: minute.count + 1 } : { windowStartMs: nowMs, count: 1 };
}
