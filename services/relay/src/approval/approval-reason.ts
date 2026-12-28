export const APPROVAL_HEADER = "x-receptor-approval";
export const REFUSAL_HEADER = "x-receptor-refusal";
export const APPROVAL_SOCKET = "approval-v1";
export const RECEIPT_TIMEOUT_MS = 10_000;
export const APPROVAL_TIMEOUT_MS = 180_000;

const REASON_TEXT = {
  offline: (name: string) => `Open Receptor on ${name}.`,
  update_needed: (name: string) => `Update Receptor on ${name}.`,
  pairing_closed: () => "Start sign-in again in your AI app.",
  no_receipt: (name: string) => `Open Receptor on ${name}.`,
  approval_expired: (name: string) => `The request on ${name} expired. Try again.`,
  client_unreadable: (name: string) => `${name} couldn't read the app's sign-in details.`,
  paused: (name: string) => `Receptor is paused on ${name}.`,
  declined: (name: string) => `Request declined on ${name}.`,
  expired: () => "Request expired. Try again.",
  over_limit: () => "Too many requests. Try again later.",
  invalid_reply: (name: string) => `Couldn't confirm approval on ${name}. Try again.`,
};

export const APPROVAL_REASONS = Object.keys(REASON_TEXT);
export type ApprovalReason = keyof typeof REASON_TEXT;

export function isApprovalReason(value: unknown): value is ApprovalReason {
  return typeof value === "string" && Object.hasOwn(REASON_TEXT, value);
}

export function toReasonText(reason: ApprovalReason, name: string): string {
  return REASON_TEXT[reason](name);
}
