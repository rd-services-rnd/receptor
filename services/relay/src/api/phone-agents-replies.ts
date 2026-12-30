import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { PhoneAgentsRefusal } from "../shared/phone-agents-refusal.ts";
import { UNCOUNTED_WINDOW_SECONDS } from "../usage/uncounted-requests.ts";

export const PHONE_AGENTS_PATH = "/v1/phone/agents";
const ADDITION_PATH = /^\/v1\/phone\/agents\/([^/]+)\/addition$/;
const ADDITION_FINISH_PATH = /^\/v1\/phone\/agents\/([^/]+)\/addition\/finish$/;

export function findAdditionAgent(path: string): string | null {
  return ADDITION_PATH.exec(path)?.[1] ?? null;
}

export function findFinishedAdditionAgent(path: string): string | null {
  return ADDITION_FINISH_PATH.exec(path)?.[1] ?? null;
}

export const PHONE_AGENTS_REFUSAL_STATUS: Record<PhoneAgentsRefusal, number> = {
  [PhoneAgentsRefusal.NotLinked]: 403,
  [PhoneAgentsRefusal.AgentGone]: 410,
  [PhoneAgentsRefusal.SignedOut]: 409,
  [PhoneAgentsRefusal.AlreadyAdded]: 409,
  [PhoneAgentsRefusal.UnknownDevice]: 409,
  [PhoneAgentsRefusal.Full]: 409,
  [PhoneAgentsRefusal.UpdateNeeded]: 409,
  [PhoneAgentsRefusal.Expired]: 410,
  [PhoneAgentsRefusal.NotApproved]: 400,
  [PhoneAgentsRefusal.Offline]: 503,
  [PhoneAgentsRefusal.TryLater]: 429,
};

export function buildPhoneAgentsRefusal(error: PhoneAgentsRefusal): Response {
  const retryAfter: Record<string, string> = error === PhoneAgentsRefusal.TryLater ? { "Retry-After": String(UNCOUNTED_WINDOW_SECONDS) } : {};
  return buildJsonReply({ error }, PHONE_AGENTS_REFUSAL_STATUS[error], { ...NO_STORE, ...retryAfter });
}
