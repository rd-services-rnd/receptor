import { ID_RE, sha256Hex } from "../shared/logic.ts";
import { createAddition, createApprovalKeys } from "../sets/set-addition.ts";
import { SET_ID } from "../sets/set-oauth.ts";
import { setObject } from "../sets/set-object.ts";
import { createSetKey, openSeal, seal } from "../sets/set-seal.ts";
import type { Profile } from "../sets/set-sign-ins.ts";
import { buildFlow } from "./approval-flow.ts";
import { type ApprovalAccess, type ApprovalRequest, buildAccessCookie, createFreshSecrets } from "./approval-session.ts";
import { type AgentRequest, buildKeptQuery } from "./authorize-query.ts";
import { canApprove } from "./choosable-phones.ts";

const SIGN_IN_SECONDS = 900;
export const ADDITION_SECONDS = 300;

export interface StartedApproval {
  nonce: string;
  cookie: string;
}

export async function canChoose({ env, session: { accountId } }: ApprovalRequest, phones: string[], chosen: string[]): Promise<boolean> {
  if (chosen.length === 0 || new Set(chosen).size !== chosen.length) return false;
  if (!chosen.every((id) => ID_RE.test(id) && phones.includes(id))) return false;
  return (await Promise.all(chosen.map((id) => canApprove(env, accountId, id, { allowWake: true })))).every(Boolean);
}

export async function buildProfile({ secret }: Pick<ApprovalRequest, "secret">, { id, key }: Pick<ApprovalAccess, "id" | "key">, agent: AgentRequest): Promise<Profile> {
  return { generation: await sha256Hex(key), ...await createApprovalKeys(key, id), client: await seal(secret, id, { query: buildKeptQuery(agent) }) };
}

export async function startSignIn(request: ApprovalRequest, agent: AgentRequest, chosen: string[]): Promise<StartedApproval | null> {
  const { env, url, phones, session: { accountId, issuedAtMs } } = request;
  if (!await canChoose(request, phones, chosen)) return null;
  const opening = await env.OWNER.get(env.OWNER.idFromName(accountId)).openAgentSet(agent.clientId, issuedAtMs);
  if (opening === null) return null;
  const { id, isSignedInBefore } = opening;
  const key = createSetKey();
  const set = setObject(env, id);
  const profile = isSignedInBefore ? await buildProfile(request, { id, key }, agent) : null;
  const flow = buildFlow(url.searchParams.toString(), createFreshSecrets(), chosen, profile?.publicKey);
  const stored = await seal(key, id, flow);
  const isStarted = profile === null ? await set.advance(accountId, null, stored) : await set.startJoin(accountId, stored, profile);
  return isStarted ? { nonce: flow.nonce, cookie: await buildAccessCookie(request, { id, key, sender: null }, SIGN_IN_SECONDS) } : null;
}

export async function startAddition(request: ApprovalRequest, id: string): Promise<StartedApproval | null> {
  const { env, secret, session: { accountId } } = request;
  if (!SET_ID.test(id) || !(await env.OWNER.get(env.OWNER.idFromName(accountId)).listAgentSets()).includes(id)) return null;
  const set = setObject(env, id);
  const profile = await set.findProfile(accountId);
  const client = profile && await openSeal(secret, id, profile.client);
  if (typeof client?.query !== "string") return null;
  const { key, sender } = await createAddition(profile!.publicKey);
  const flow = buildFlow(client.query, createFreshSecrets());
  if (!await set.startAddition(accountId, await seal(key, id, flow))) return null;
  return { nonce: flow.nonce, cookie: await buildAccessCookie(request, { id, key, sender }, ADDITION_SECONDS) };
}
