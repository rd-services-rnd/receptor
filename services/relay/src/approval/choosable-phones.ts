import type { Env } from "../env.ts";
import { CONNECTED_LABEL, toPhoneName } from "../owner/owner-devices.ts";
import type { PhoneLabel } from "../owner/phone-choice-pages.ts";

export interface ChoosablePhone extends PhoneLabel {
  canJoin: boolean;
  isUnderMore: boolean;
  seenMs: number;
}

const RELATIVE = new Intl.RelativeTimeFormat("en-GB", { numeric: "auto" });
const UPDATE_NEEDED = "Update needed";

function toLastSeenText(seenMs: number | null, nowMs: number): string {
  if (seenMs === null) return "Not connected yet";
  const minutes = Math.floor((nowMs - seenMs) / 60_000);
  if (minutes < 1) return "Last seen just now";
  if (minutes < 60) return `Last seen ${RELATIVE.format(-minutes, "minute")}`;
  const hours = Math.floor(minutes / 60);
  return `Last seen ${hours < 24 ? RELATIVE.format(-hours, "hour") : RELATIVE.format(-Math.floor(hours / 24), "day")}`;
}

export async function canApprove(env: Env, accountId: string, phoneId: string, options?: { allowWake: boolean }): Promise<boolean> {
  const phone = env.PHONE.get(env.PHONE.idFromName(phoneId));
  return await phone.supportsDeviceSets(accountId, options) && await phone.supportsNamedApprovals(accountId, options);
}

export async function listChoosablePhones(env: Env, accountId: string, phoneIds: string[], nowMs: number): Promise<ChoosablePhone[]> {
  const phones = await Promise.all(phoneIds.map((id) => findChoosablePhone(env, accountId, id, nowMs)));
  return phones.filter((phone) => phone !== null)
    .sort((a, b) => Number(a.isUnderMore) - Number(b.isUnderMore) || (a.isUnderMore ? b.seenMs - a.seenMs : 0));
}

async function findChoosablePhone(env: Env, accountId: string, id: string, nowMs: number): Promise<ChoosablePhone | null> {
  const status = await env.PHONE.get(env.PHONE.idFromName(id)).findPhoneStatus(accountId, true);
  if (status === null) return null;
  const { isConnected, deviceName, hidden = false } = status;
  const seenMs = status.lastSeenMs;
  const canJoin = (isConnected || status.platform === "ios") && await canApprove(env, accountId, id, { allowWake: true });
  const state = !isConnected ? toLastSeenText(seenMs, nowMs) : canJoin ? CONNECTED_LABEL : UPDATE_NEEDED;
  return { id, name: toPhoneName(id, deviceName), state, canJoin, isUnderMore: hidden || (!isConnected && !canJoin), seenMs: seenMs ?? 0 };
}
