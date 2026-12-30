import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { UNCOUNTED_WINDOW_SECONDS } from "../usage/uncounted-requests.ts";

export const PHONE_AGENTS_PATH = "/v1/phone/agents";

export enum PhoneAgentsRefusal {
  NotLinked = "not_linked",
  TryLater = "try_later",
}

export const PHONE_AGENTS_REFUSAL_STATUS: Record<PhoneAgentsRefusal, number> = {
  [PhoneAgentsRefusal.NotLinked]: 403,
  [PhoneAgentsRefusal.TryLater]: 429,
};

export function buildPhoneAgentsRefusal(error: PhoneAgentsRefusal): Response {
  const retryAfter: Record<string, string> = error === PhoneAgentsRefusal.TryLater ? { "Retry-After": String(UNCOUNTED_WINDOW_SECONDS) } : {};
  return buildJsonReply({ error }, PHONE_AGENTS_REFUSAL_STATUS[error], { ...NO_STORE, ...retryAfter });
}
