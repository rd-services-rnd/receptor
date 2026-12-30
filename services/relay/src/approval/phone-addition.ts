import type { Env } from "../env.ts";
import type { FinishedAddition, PhoneAddition } from "../sets/set-additions.ts";
import { setObject } from "../sets/set-object.ts";
import { openSeal, seal } from "../sets/set-seal.ts";
import { PhoneAgentsRefusal } from "../shared/phone-agents-refusal.ts";
import type { FreshSecrets } from "./approval-flow.ts";
import { createFreshSecrets } from "./approval-session.ts";
import { ADDITION_SECONDS } from "./approval-start.ts";
import { type AgentRequest, parseAgentRequest, parsePhoneCallback } from "./authorize-query.ts";
import { canApprove } from "./choosable-phones.ts";
import { buildPhoneQuery } from "./phone-approval.ts";
import { redeemClaimedAnswer } from "./phone-landing.ts";

export interface AddingPhone {
  env: Env;
  secret: string;
  origin: string;
  account: string;
  phoneId: string;
  agentId: string;
}

export interface AdditionAnswer {
  ticket: string;
  location: string;
}

export interface StartedAddition {
  kind: "started";
  ticket: string;
  authorizeQuery: string;
  expiresAtMs: number;
}

type Refused = Extract<FinishedAddition, { kind: "refused" }>;

interface Ticket extends FreshSecrets, PhoneAddition {
  query: string;
  account: string;
}

const refuse = (refusal: PhoneAgentsRefusal): Refused => ({ kind: "refused", refusal });

function toContext(agentId: string): string {
  return agentId + "/addition";
}

async function isConnectedAgent({ env, account, agentId }: AddingPhone): Promise<boolean> {
  return (await env.OWNER.get(env.OWNER.idFromName(account)).listAgentSets()).includes(agentId);
}

async function isPhoneConnected({ env, account, phoneId }: AddingPhone): Promise<boolean> {
  return (await env.PHONE.get(env.PHONE.idFromName(phoneId)).findPhoneStatus(account))?.isConnected ?? false;
}

export async function startPhoneAddition(phone: AddingPhone, device: string | null): Promise<StartedAddition | Refused> {
  const { env, secret, origin, account, phoneId, agentId } = phone;
  if (!await isConnectedAgent(phone)) return refuse(PhoneAgentsRefusal.AgentGone);
  if (!await canApprove(env, account, phoneId, { allowWake: true })) return refuse(await isPhoneConnected(phone) ? PhoneAgentsRefusal.UpdateNeeded : PhoneAgentsRefusal.TryLater);
  const fresh = createFreshSecrets();
  const expiresAtMs = Date.now() + ADDITION_SECONDS * 1000;
  const opened = await setObject(env, agentId).openPhoneAddition(account, { nonce: fresh.nonce, phoneId }, device, expiresAtMs);
  if (opened.kind === "refused") return opened;
  const client = await openSeal(secret, agentId, opened.client);
  if (typeof client?.query !== "string") return refuse(PhoneAgentsRefusal.AgentGone);
  const ticket: Ticket = { ...fresh, query: client.query, account, phoneId, replaces: opened.replaces };
  return { kind: "started", ticket: await seal(secret, toContext(agentId), ticket), authorizeQuery: await buildPhoneQuery(client.query, fresh, origin), expiresAtMs };
}

async function openTicket({ secret, origin, account, phoneId, agentId }: AddingPhone, sealed: string): Promise<Ticket & { agent: AgentRequest } | null> {
  const opened = await openSeal(secret, toContext(agentId), sealed);
  if (opened?.account !== account || opened.phoneId !== phoneId) return null;
  const { nonce, verifier, query, replaces } = opened;
  if (typeof nonce !== "string" || typeof verifier !== "string" || typeof query !== "string" || (replaces !== null && typeof replaces !== "string")) return null;
  const agent = parseAgentRequest(new URLSearchParams(query), origin);
  return agent && { nonce, verifier, query, account, phoneId, replaces, agent };
}

export async function finishPhoneAddition(phone: AddingPhone, { ticket, location }: AdditionAnswer): Promise<FinishedAddition> {
  const { env, origin, account, phoneId, agentId } = phone;
  if (!await isConnectedAgent(phone)) return refuse(PhoneAgentsRefusal.AgentGone);
  const opened = await openTicket(phone, ticket);
  if (opened === null) return refuse(PhoneAgentsRefusal.Expired);
  const { nonce, verifier, agent } = opened;
  const set = setObject(env, agentId);
  const callback = parsePhoneCallback(location, agent, nonce, origin);
  if (callback.kind !== "code") {
    await set.dropQuestion(nonce);
    return refuse(PhoneAgentsRefusal.NotApproved);
  }
  if (!await isPhoneConnected(phone)) return refuse(PhoneAgentsRefusal.Offline);
  const refusal = await set.claimPhoneAddition(account, opened);
  if (refusal !== null) return refuse(refusal);
  const finished = await redeemClaimedAnswer(env, set, { id: agentId, account, phoneId, origin, nonce, verifier, joining: null, code: callback.code, agent },
    async ({ phone: named, issue }): Promise<FinishedAddition> => set.finishPhoneAddition(account, opened, named, issue));
  if (typeof finished === "string") return refuse(finished === "not_sent" ? PhoneAgentsRefusal.Offline : PhoneAgentsRefusal.NotApproved);
  return finished;
}
