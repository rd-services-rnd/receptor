import type { Env } from "../env.ts";
import type { PhoneStatus } from "../phone/phone-status.ts";
import type { PhoneLabel } from "./phone-choice-pages.ts";

const UNNAMED_PHONE_ID_CHARS = 4;

export function toPhoneName(id: string, deviceName: string | null): string {
  return deviceName ?? `Phone ending ${id.slice(-UNNAMED_PHONE_ID_CHARS)}`;
}

const LABEL_TIME = new Intl.DateTimeFormat("en-GB", { dateStyle: "medium", timeStyle: "short", timeZone: "UTC" });

export async function listPhoneLabels(env: Env, accountId: string, phones: string[]): Promise<PhoneLabel[]> {
  const labels: PhoneLabel[] = [];
  for (const id of phones) {
    const status = await env.PHONE.get(env.PHONE.idFromName(id)).findPhoneStatus(accountId);
    labels.push({
      id,
      name: toPhoneName(id, status?.deviceName ?? null),
      state: toPhoneStateText(status),
    });
  }
  return labels;
}

export const CONNECTED_LABEL = "Connected";

function toPhoneStateText(status: PhoneStatus | null): string {
  if (status?.isConnected) return CONNECTED_LABEL;
  return status?.lastSeenMs ? `Disconnected since ${LABEL_TIME.format(new Date(status.lastSeenMs))} UTC` : "Not connected yet";
}
