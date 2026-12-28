import type { Phone } from "../../../src/api/owner-api.ts";
import { type RelayRefusal, RelayRefusalKind } from "../../../src/phone/phone-status.ts";
import { type StateText, Tone } from "../controls/tone.ts";
import { toCounted } from "../controls/plain-list.ts";

export const REFUSAL_LABELS: Record<RelayRefusalKind, string> = {
  [RelayRefusalKind.Offline]: "Phone disconnected",
  [RelayRefusalKind.NoAnswer]: "Phone didn't answer",
  [RelayRefusalKind.EarlierInstall]: "Agent used a previous sign-in",
  [RelayRefusalKind.OverLimit]: "Account over its limit",
  [RelayRefusalKind.WakeTimeout]: "Phone didn't wake in time",
};

const PLATFORM_LABELS: Record<NonNullable<Phone["platform"]>, string> = { android: "Android", ios: "iPhone" };

export function hasConnected(phone: Phone): boolean {
  return phone.isConnected || phone.lastSeenAtMs !== null;
}

export function toPhoneStateText(phone: Phone): StateText {
  if (phone.isConnected) return { tone: Tone.Good, word: "Connected" };
  return { tone: Tone.Quiet, word: hasConnected(phone) ? "Disconnected" : "Not connected yet" };
}

export function toPlatformText({ platform }: Phone): string | null {
  return platform === null ? null : PLATFORM_LABELS[platform];
}

export interface ShownRefusal extends RelayRefusal {
  kind: RelayRefusalKind;
  label: string;
}

export function listRefusals({ refusals }: Phone): ShownRefusal[] {
  return Object.values(RelayRefusalKind).flatMap((kind) => {
    const refusal = refusals[kind];
    return refusal === undefined ? [] : [{ kind, label: REFUSAL_LABELS[kind], ...refusal }];
  }).sort((a, b) => b.latestMs - a.latestMs);
}

export function countRefusals(phone: Phone): number {
  return listRefusals(phone).reduce((sum, { count }) => sum + count, 0);
}

export function findLatestRefusal(phone: Phone): ShownRefusal | null {
  return listRefusals(phone).find(({ count }) => count > 0) ?? null;
}

export function findToDropText({ agentsToDrop, isConnected }: Phone): string | null {
  if (!(agentsToDrop > 0)) return null;
  const agents = toCounted(agentsToDrop, "agent");
  return isConnected ? `Dropping ${agents}` : `Will drop ${agents} when it's back online`;
}
