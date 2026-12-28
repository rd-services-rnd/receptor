import type { PhoneConnection } from "../../../src/api/owner-api.ts";
import { HEALTH_CONTRACT } from "../../../src/owner/health-contract.ts";
import { type StateText, Tone } from "../controls/tone.ts";
import { toVisible } from "../controls/visible-text.ts";

const MODE_LABELS: Record<string, string | undefined> = {
  ask_me_first: "Ask me first",
  read_only: "Read only",
  careful: "Careful",
  trusted: "Trusted",
  autopilot: "Autopilot",
  full_access: "Full access",
};

const REASON_LABELS: Record<string, string | undefined> = HEALTH_CONTRACT.reasonText;
const SIGNED_OUT_START = "Signed out: ";

export function toModeText(mode: string | null): string | null {
  if (mode === null || mode === "") return null;
  return Object.hasOwn(MODE_LABELS, mode) ? MODE_LABELS[mode] ?? null : toVisible(mode);
}

export function findReasonText(reason: string | null): string | null {
  return reason !== null && Object.hasOwn(REASON_LABELS, reason) ? REASON_LABELS[reason] ?? null : null;
}

export function isSignedOutOnPhone({ signIn }: PhoneConnection): boolean {
  return signIn.state === "signed_out";
}

export function toConnectionStateText(connection: PhoneConnection): StateText {
  if (isSignedOutOnPhone(connection)) return { tone: Tone.Problem, word: "Signed out" };
  if (connection.isPaused) return { tone: Tone.Attention, word: "Paused" };
  switch (connection.signIn.state) {
    case "ends_soon": return { tone: Tone.Attention, word: "Sign-in ends soon" };
    case "valid": return { tone: Tone.Good, word: "Signed in" };
    default: return { tone: Tone.Quiet, word: "Sign-in unknown" };
  }
}

export function findConnectionNote(connection: PhoneConnection): string | null {
  if (isSignedOutOnPhone(connection)) {
    const reason = findReasonText(connection.signIn.reason);
    if (reason === null) return null;
    const detail = reason.startsWith(SIGNED_OUT_START) ? reason.slice(SIGNED_OUT_START.length) : reason;
    return detail.charAt(0).toUpperCase() + detail.slice(1);
  }
  return connection.isPaused ? "Resume it on the phone" : null;
}
