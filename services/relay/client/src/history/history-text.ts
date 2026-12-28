import { GatewayPurpose } from "../../../src/gateway/gateway-purpose.ts";
import { CallEnd, type ConnectionRecord, PhoneSocketEnd, TimeBand } from "../../../src/phone/connection-records.ts";

export const CALL_LABELS: Record<CallEnd, string> = {
  [CallEnd.Answered]: "Slow answer",
  [CallEnd.Failed]: "Answer failed",
  [CallEnd.Timeout]: "No answer in time",
  [CallEnd.Silent]: "Phone stopped responding",
  [CallEnd.Closed]: "Phone disconnected during a request",
  [CallEnd.Offline]: "Phone disconnected",
  [CallEnd.WakeTimeout]: "Phone didn't wake in time",
  [CallEnd.CallerLeft]: "Agent stopped waiting",
  [CallEnd.OverLimit]: "Account over its limit",
};

export const SOCKET_LABELS: Record<PhoneSocketEnd, string> = {
  [PhoneSocketEnd.Replaced]: "Phone reconnected",
  [PhoneSocketEnd.Silent]: "Disconnected, phone not responding",
  [PhoneSocketEnd.Lost]: "Phone disconnected",
};

const PURPOSE_LABELS: Partial<Record<GatewayPurpose, string>> = {
  [GatewayPurpose.DeviceSet]: "Agent request",
  [GatewayPurpose.FileLink]: "File link",
  [GatewayPurpose.Narrow]: "Dashboard control",
};

export const BAND_LABELS: Record<TimeBand, string> = {
  [TimeBand.UnderSecond]: "Under 1 second",
  [TimeBand.UnderFiveSeconds]: "1 to 5 seconds",
  [TimeBand.UnderTwentySeconds]: "5 to 20 seconds",
  [TimeBand.UnderMinute]: "20 to 60 seconds",
  [TimeBand.UnderFiveMinutes]: "1 to 5 minutes",
  [TimeBand.UnderHour]: "5 to 60 minutes",
  [TimeBand.UnderDay]: "1 to 24 hours",
  [TimeBand.DayOrMore]: "Over a day",
};

const NOT_KNOWN = "Not known";
const PHONE_CONNECTION = "Phone's connection";

export interface HistoryLine {
  what: string;
  purpose: string;
  lasted: string;
}

export function toHistoryLine(record: ConnectionRecord): HistoryLine {
  const band = record.kind === "call" ? record.total : record.lasted;
  return {
    what: record.kind === "call" ? CALL_LABELS[record.end] : SOCKET_LABELS[record.end],
    purpose: record.kind === "call" ? PURPOSE_LABELS[record.purpose] ?? NOT_KNOWN : PHONE_CONNECTION,
    lasted: band === null ? NOT_KNOWN : BAND_LABELS[band] ?? NOT_KNOWN,
  };
}

export function listNewestFirst(records: readonly ConnectionRecord[]): ConnectionRecord[] {
  return records.filter((record) => toHistoryLine(record).what !== undefined).sort((a, b) => b.atMs - a.atMs);
}
