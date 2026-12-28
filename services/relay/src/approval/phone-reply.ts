import { parseJsonObject } from "../shared/json-object.ts";
import { isJsonType } from "../shared/json-reply.ts";
import { isApprovalReason, REFUSAL_HEADER } from "./approval-reason.ts";
import { buildWaitingAnswer, type PhoneAnswer, type PhoneReplyText } from "./phone-answer.ts";
import { parsePhonePage } from "./phone-page-answer.ts";

export enum ApprovalStatus {
  Waiting = "waiting",
  Answered = "answered",
  Refused = "refused",
}

export function parsePhoneReply(reply: PhoneReplyText): PhoneAnswer {
  const { status, headers, text } = reply;
  const refusal = headers.get(REFUSAL_HEADER);
  if (isApprovalReason(refusal)) return { kind: "refused", reason: refusal };
  if (status === 429) return { kind: "refused", reason: "over_limit" };
  if (status >= 500) return { kind: "unreachable" };
  return isJsonType(headers.get("content-type")) ? parseStatusReply(text) : parsePhonePage(reply);
}

function parseStatusReply(text: string): PhoneAnswer {
  const value = parseJsonObject(text, "Phone approval reply unreadable");
  switch (value?.status) {
    case ApprovalStatus.Waiting: return buildWaitingAnswer(value.id, value.matchNumber);
    case ApprovalStatus.Answered: return typeof value.location === "string" ? { kind: "answered", location: value.location } : { kind: "unreadable" };
    case ApprovalStatus.Refused: return { kind: "refused", reason: isApprovalReason(value.reason) ? value.reason : null };
    default: return { kind: "unreadable" };
  }
}
