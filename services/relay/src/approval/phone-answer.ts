import type { ApprovalReason } from "./approval-reason.ts";

const PENDING_ID = /^[A-Za-z0-9_-]{1,128}$/;
const MATCH_NUMBER = /^\d{2}$/;

export type PhoneAnswer =
  | { kind: "waiting"; pending: string; matchNumber: string | null }
  | { kind: "answered"; location: string }
  | { kind: "refused"; reason: ApprovalReason | null }
  | { kind: "unreachable" }
  | { kind: "unreadable" };

export interface PhoneReplyText {
  status: number;
  headers: Headers;
  text: string;
}

export function buildWaitingAnswer(pending: unknown, matchNumber: unknown): PhoneAnswer {
  if (typeof pending !== "string" || !PENDING_ID.test(pending)) return { kind: "unreadable" };
  return { kind: "waiting", pending, matchNumber: typeof matchNumber === "string" && MATCH_NUMBER.test(matchNumber) ? matchNumber : null };
}
