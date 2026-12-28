import { isJsonObject } from "../shared/logic.ts";

export const GATEWAY_WAKE_HEADER = "x-receptor-wake";
export const GATEWAY_WAKE_AWAITING = "awaiting";
export const GATEWAY_AWAITING_WAKE_TAG = "gateway-awaiting-wake";

export interface WakeWaitOptions {
  silentGraceMs: number;
  wakeTimeoutMs: number;
  onEscalate: (() => Promise<void> | void) | null;
  onTimeout: () => void;
}

export interface GatewayWakeOptions extends Omit<WakeWaitOptions, "onTimeout"> {
  requestId: string;
}

export function buildAwakeFrame(id: string): string {
  return JSON.stringify({ t: "awake", id });
}

export function isAwakeFrameFor(raw: unknown, id: string): boolean {
  if (typeof raw !== "string") return false;
  try {
    const value: unknown = JSON.parse(raw);
    return isJsonObject(value) && value.t === "awake" && value.id === id;
  } catch {
    console.warn("Invalid gateway wake frame");
    return false;
  }
}

export function startWakeWait(options: WakeWaitOptions): { cancel(): void } {
  const { onEscalate, onTimeout, silentGraceMs, wakeTimeoutMs } = options;
  async function escalate(): Promise<void> {
    try { await onEscalate?.(); }
    catch { console.warn("Wake alert escalation failed"); }
  }

  const alert = onEscalate && silentGraceMs < wakeTimeoutMs ? setTimeout(escalate, silentGraceMs) : null;
  const timeout = setTimeout(() => {
    cancel();
    onTimeout();
  }, wakeTimeoutMs);

  function cancel(): void {
    if (alert !== null) clearTimeout(alert);
    clearTimeout(timeout);
  }

  return { cancel };
}
