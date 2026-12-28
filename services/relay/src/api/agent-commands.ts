import type { SignedInRequest } from "../owner/owner-request.ts";
import type { Env } from "../env.ts";
import type { OrderedEnding } from "../sets/set-endings.ts";
import { RenameResult } from "../sets/set-members.ts";
import { setObject } from "../sets/set-object.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { buildFailureReply } from "./api-replies.ts";
import {
  type AgentOutcome, ApiError, type CutOffReply, type DisconnectAgentsReply, type DisconnectAgentsRequest, type PhoneOutcome, PhoneResult,
  type RemoveAgentPhoneRequest, type RenameAgentPhoneReply, type RenameAgentPhoneRequest, type SignOutAgentSignInRequest,
} from "./owner-api.ts";

export async function serveDisconnectAgents({ env, session: { accountId } }: SignedInRequest, { agentIds }: DisconnectAgentsRequest): Promise<Response> {
  const agents = await Promise.all(agentIds.map((agentId) => disconnectAgent(env, accountId, agentId)));
  return buildJsonReply({ agents } satisfies DisconnectAgentsReply, 200, NO_STORE);
}

export async function serveSignOutAgentSignIn({ env, session: { accountId } }: SignedInRequest, { agentId, signInId }: SignOutAgentSignInRequest): Promise<Response> {
  const agent = setObject(env, agentId);
  const endings = await agent.signOutSignIn(accountId, signInId);
  if (endings !== null) return buildJsonReply(await waitForPhones(env, endings), 200, NO_STORE);
  return buildFailureReply(await agent.findSummary(accountId) === null ? ApiError.UnknownAgent : ApiError.UnknownSignIn);
}

export async function serveRemoveAgentPhone({ env, session: { accountId } }: SignedInRequest, { agentId, phoneId }: RemoveAgentPhoneRequest): Promise<Response> {
  const agent = setObject(env, agentId);
  const endings = await agent.removePhone(accountId, phoneId);
  if (endings !== null) return buildJsonReply(await waitForPhones(env, endings), 200, NO_STORE);
  return buildFailureReply(await agent.findSummary(accountId) === null ? ApiError.UnknownAgent : ApiError.UnknownAgentPhone);
}

export async function serveRenameAgentPhone({ env, session: { accountId } }: SignedInRequest, { agentId, phoneId, device }: RenameAgentPhoneRequest): Promise<Response> {
  const renamed = await setObject(env, agentId).rename(accountId, phoneId, device);
  if (renamed === RenameResult.Unknown) return buildFailureReply(ApiError.UnknownAgent);
  const reply: RenameAgentPhoneReply = renamed === RenameResult.Renamed ? { kind: "renamed" } : { kind: "refused", reason: renamed };
  return buildJsonReply(reply, 200, NO_STORE);
}

async function disconnectAgent(env: Env, accountId: string, agentId: string): Promise<AgentOutcome> {
  const endings = await setObject(env, agentId).disconnect(accountId);
  return endings === null ? { agentId, isFound: false, isCutOff: false, phones: [] } : { agentId, isFound: true, ...await waitForPhones(env, endings) };
}

async function waitForPhones(env: Env, endings: OrderedEnding[]): Promise<CutOffReply> {
  return { isCutOff: true, phones: await Promise.all(endings.map((ending) => waitForPhone(env, ending))) };
}

async function waitForPhone(env: Env, { phoneId, ref, kind, isQueued }: OrderedEnding): Promise<PhoneOutcome> {
  if (!isQueued) return { phoneId, result: PhoneResult.NoAnswer };
  return { phoneId, result: await env.PHONE.get(env.PHONE.idFromName(phoneId)).waitForEnding(ref, kind) };
}
