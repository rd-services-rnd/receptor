import type { Env } from "../env.ts";
import type { Question } from "../sets/set-questions.ts";
import { findSetSecret, openSeal, seal } from "../sets/set-seal.ts";
import { type AgentRequest, parseAgentRequest, parsePhoneCallback } from "./authorize-query.ts";
import { checkWithPhone } from "./phone-approval.ts";
import { landPhone, type LandingSet } from "./phone-landing.ts";

export const CODE_LIFETIME_MS = 130_000;

export interface AskedApproval {
  query: string;
  verifier: string;
  joining: string;
  pending: string;
  origin: string;
}

function toContext(id: string): string {
  return id + "/question";
}

export function sealQuestion(secret: string, id: string, asked: AskedApproval): Promise<string> {
  return seal(secret, toContext(id), asked);
}

async function openQuestion(env: Env, id: string, sealed: string | null): Promise<AskedApproval & { agent: AgentRequest } | null> {
  const secret = findSetSecret(env);
  const opened = secret === null || sealed === null ? null : await openSeal(secret, toContext(id), sealed);
  if (opened === null) return null;
  const { query, verifier, joining, pending, origin } = opened;
  if (typeof query !== "string" || typeof verifier !== "string" || typeof joining !== "string" || typeof pending !== "string" || typeof origin !== "string") return null;
  const agent = parseAgentRequest(new URLSearchParams(query), origin);
  return agent && { query, verifier, joining, pending, origin, agent };
}

export async function checkUnattended(env: Env, set: LandingSet, { id, account }: { id: string; account: string }, { nonce, phoneId, sealed }: Question): Promise<void> {
  const asked = await openQuestion(env, id, sealed);
  if (asked === null) return set.dropQuestion(nonce);
  const { verifier, joining, pending, origin, agent } = asked;
  const answer = await checkWithPhone({ env, origin, account }, phoneId, pending);
  if (answer.kind === "refused" && answer.reason !== "over_limit") return set.dropQuestion(nonce);
  if (answer.kind !== "answered") return;
  const callback = parsePhoneCallback(answer.location, agent, nonce, origin);
  if (callback.kind !== "code") return set.dropQuestion(nonce);
  await landPhone(env, set, { id, account, origin, phoneId, nonce, verifier, joining, code: callback.code, agent });
}
