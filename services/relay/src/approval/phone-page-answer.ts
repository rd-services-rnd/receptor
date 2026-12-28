import { buildWaitingAnswer, type PhoneAnswer, type PhoneReplyText } from "./phone-answer.ts";

const WAIT_ADDRESS = /\/authorize\/wait\?id=([A-Za-z0-9_-]{1,128})["']/;
const SHOWN_NUMBER = /<p class="match">(\d{2})<\/p>/;

export function parsePhonePage({ status, headers, text }: PhoneReplyText): PhoneAnswer {
  if (status === 200) return buildWaitingAnswer(WAIT_ADDRESS.exec(text)?.[1], SHOWN_NUMBER.exec(text)?.[1]);
  if (status === 400) return { kind: "refused", reason: null };
  const location = headers.get("location");
  return status === 302 && location !== null ? { kind: "answered", location } : { kind: "unreadable" };
}
