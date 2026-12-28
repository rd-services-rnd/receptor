import { ApiPath } from "../../../src/api/owner-api.ts";

export const ACTIVITY_PAGE_ENTRIES = 50;

export function toPhoneConnectionsPath(phoneId: string): string {
  return `${ApiPath.PhoneConnections}?${new URLSearchParams({ phone: phoneId })}`;
}

export function toPhoneHistoryPath(phoneId: string): string {
  return `${ApiPath.PhoneHistory}?${new URLSearchParams({ phone: phoneId })}`;
}

export function toPhoneActivityPath(phoneId: string, beforeSeq: number | null): string {
  const query = new URLSearchParams({ phone: phoneId, limit: String(ACTIVITY_PAGE_ENTRIES) });
  if (beforeSeq !== null) query.set("before", String(beforeSeq));
  return `${ApiPath.PhoneActivity}?${query}`;
}
