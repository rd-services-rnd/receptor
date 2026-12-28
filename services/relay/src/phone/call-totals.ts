import { CallEnd, type EndedCall, toTimeBand } from "./connection-records.ts";
import type { PhoneSeen } from "./phone-status.ts";

export interface CallTotalsEnv {
  CALL_TOTALS?: AnalyticsEngineDataset;
}

const ANSWERED_SAMPLE_SIZE = 10;
const UNKNOWN = "unknown";

export function recordCallTotal(totals: AnalyticsEngineDataset | undefined, call: EndedCall, seen: PhoneSeen | null, nowMs: number, random: () => number): void {
  if (totals === undefined) return;
  const isAnswered = call.end === CallEnd.Answered;
  if (isAnswered && random() * ANSWERED_SAMPLE_SIZE >= 1) return;
  try {
    totals.writeDataPoint({
      indexes: [call.end],
      blobs: [
        call.end,
        call.purpose,
        seen?.platform ?? UNKNOWN,
        seen?.appVersion ?? UNKNOWN,
        call.firstFrameAtMs === null ? "none" : toTimeBand(call.firstFrameAtMs - call.startedAtMs),
        toTimeBand(nowMs - call.startedAtMs),
      ],
      doubles: [isAnswered ? ANSWERED_SAMPLE_SIZE : 1],
    });
  } catch {
    console.warn("Call total write failed");
  }
}
