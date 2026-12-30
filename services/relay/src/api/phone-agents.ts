import type { Env } from "../env.ts";
import { type AddingPhone, finishPhoneAddition, type AdditionAnswer, startPhoneAddition } from "../approval/phone-addition.ts";
import { buildGatewayOrigin, isGatewayConfigured } from "../gateway/gateway-route.ts";
import { toPhoneName } from "../owner/owner-devices.ts";
import type { EnrolledPhone, PhoneStatus } from "../phone/phone-status.ts";
import { findSetSecret } from "../sets/set-seal.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import type { PhoneBearer } from "../shared/logic.ts";
import { PhoneAgentsRefusal } from "../shared/phone-agents-refusal.ts";
import { UncountedRequest } from "../usage/uncounted-requests.ts";
import { listAgents } from "./agent-overview.ts";
import { type Agent, type AgentPhone, AgentState } from "./owner-api.ts";
import { buildPhoneAgentsRefusal } from "./phone-agents-replies.ts";

export interface ConnectedPhone {
  device: string;
  name: string;
  lastSeenAtMs: number | null;
  isThisPhone: boolean;
  isSignedOut: boolean;
  mayBeReplaced: boolean;
}

export interface ConnectedAgent extends Pick<Agent, "id" | "appName" | "appHost" | "lastUsedAtMs"> {
  state: AgentState.SignedIn | AgentState.SignedOut;
  phones: ConnectedPhone[];
}

export function canServePhoneAgents(env: Env): boolean {
  return env.OWNER_AUTH !== "none" && isGatewayConfigured(env) && findSetSecret(env) !== null;
}

interface AskingPhone extends EnrolledPhone {
  id: string;
  accountId: string;
}

async function admitPhone(env: Env, { id, secret }: PhoneBearer, kind: UncountedRequest): Promise<AskingPhone | PhoneAgentsRefusal | null> {
  const me = await env.PHONE.get(env.PHONE.idFromName(id)).findEnrolled(secret);
  if (me === null) return null;
  if (me.accountId === null) return PhoneAgentsRefusal.NotLinked;
  const owner = env.OWNER.get(env.OWNER.idFromName(me.accountId));
  if (await owner.isBlocked()) return PhoneAgentsRefusal.NotLinked;
  if (!await owner.admitUncounted(kind, Date.now())) return PhoneAgentsRefusal.TryLater;
  return { ...me, id, accountId: me.accountId };
}

export async function servePhoneAgents(env: Env, bearer: PhoneBearer): Promise<Response | null> {
  const me = await admitPhone(env, bearer, UncountedRequest.OwnerRead);
  if (me === null) return null;
  if (typeof me === "string") return buildPhoneAgentsRefusal(me);
  return buildJsonReply({ agents: await listConnectedAgents(env, me.accountId, me) }, 200, NO_STORE);
}

export async function servePhoneAdditionStart(env: Env, bearer: PhoneBearer, agentId: string, device: string | null): Promise<Response | null> {
  return serveAddition(env, bearer, agentId, async (phone) => {
    const started = await startPhoneAddition(phone, device);
    if (started.kind === "refused") return started.refusal;
    const { ticket, authorizeQuery, expiresAtMs } = started;
    return { ticket, authorizeQuery, expiresAtMs };
  });
}

export async function servePhoneAdditionFinish(env: Env, bearer: PhoneBearer, agentId: string, answer: AdditionAnswer): Promise<Response | null> {
  return serveAddition(env, bearer, agentId, async (phone) => {
    const finished = await finishPhoneAddition(phone, answer);
    return finished.kind === "refused" ? finished.refusal : { device: finished.device };
  });
}

async function serveAddition(env: Env, bearer: PhoneBearer, agentId: string, act: (phone: AddingPhone) => Promise<object | PhoneAgentsRefusal>): Promise<Response | null> {
  const me = await admitPhone(env, bearer, UncountedRequest.PhoneAddition);
  if (me === null) return null;
  const reply = typeof me === "string" ? me : await act({ env, secret: findSetSecret(env)!, origin: buildGatewayOrigin(env), account: me.accountId, phoneId: me.id, agentId });
  return typeof reply === "string" ? buildPhoneAgentsRefusal(reply) : buildJsonReply(reply, 200, NO_STORE);
}

async function listConnectedAgents(env: Env, accountId: string, me: AskingPhone): Promise<ConnectedAgent[]> {
  const agents = await listAgents(env, accountId, { origin: buildGatewayOrigin(env), routeKey: env.GATEWAY_ROUTE_KEY! }, Date.now());
  const connected = await Promise.all(agents.map(async ({ id, appName, appHost, state, lastUsedAtMs, phones }) => {
    if (state !== AgentState.SignedIn && state !== AgentState.SignedOut) return null;
    return { id, appName, appHost, state, lastUsedAtMs, phones: await Promise.all(phones.map((phone) => findConnectedPhone(env, accountId, phone, me))) };
  }));
  return connected.filter((agent) => agent !== null);
}

async function findConnectedPhone(env: Env, accountId: string, { phoneId, device, isSignedOut }: AgentPhone, me: AskingPhone): Promise<ConnectedPhone> {
  const status = await env.PHONE.get(env.PHONE.idFromName(phoneId)).findPhoneStatus(accountId, true);
  return {
    device,
    name: status === null ? device : toPhoneName(phoneId, status.deviceName),
    lastSeenAtMs: status?.lastSeenMs ?? null,
    isThisPhone: phoneId === me.id,
    isSignedOut,
    mayBeReplaced: phoneId !== me.id && status !== null && isLikelyPredecessor(status, me),
  };
}

function isLikelyPredecessor({ isConnected, lastSeenMs, platform }: PhoneStatus, me: EnrolledPhone): boolean {
  return !isConnected && platform !== undefined && platform === me.platform && lastSeenMs !== null && lastSeenMs < me.addedAtMs;
}
