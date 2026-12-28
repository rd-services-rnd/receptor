import { buildGatewayOrigin } from "../gateway/gateway-route.ts";
import { MCP_PATH } from "../gateway/gateway-path.ts";
import type { Env } from "../env.ts";
import { ACCOUNT_PHONES_MAX } from "../owner/account-phones.ts";
import type { UsageReport } from "../owner/owner.ts";
import { toPhoneName } from "../owner/owner-devices.ts";
import type { SignedInRequest } from "../owner/owner-request.ts";
import type { PhoneStatus } from "../phone/phone-status.ts";
import { findSetSecret } from "../sets/set-seal.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { type FairUseLimits, toNextDayMs, toNextMonthMs } from "../usage/limits.ts";
import { findTierLimits } from "../usage/tier.ts";
import { listAgents } from "./agent-overview.ts";
import type { Overview, Phone, Usage, UsageLimits } from "./owner-api.ts";

export async function serveOverview({ env, auth, origin, routeKey, session }: SignedInRequest): Promise<Response> {
  const nowMs = Date.now();
  const { accountId } = session;
  const hasAgents = findSetSecret(env) !== null;
  const [phones, agents, usage] = await Promise.all([
    listPhones(env, accountId), hasAgents ? listAgents(env, accountId, { origin, routeKey }, nowMs) : [], findUsage(env, accountId, nowMs),
  ]);
  const overview: Overview = {
    atMs: nowMs,
    accountLabel: session.accountLabel,
    receptorAddress: buildGatewayOrigin(env) + MCP_PATH,
    canDeleteAccount: auth.kind === "clerk",
    hasPlans: env.plans !== undefined,
    hasAgents,
    phonesMax: ACCOUNT_PHONES_MAX,
    phones,
    agents,
    usage,
  };
  return buildJsonReply(overview, 200, NO_STORE);
}

async function listPhones(env: Env, accountId: string): Promise<Phone[]> {
  const ids = await env.OWNER.get(env.OWNER.idFromName(accountId)).listPhones();
  const phones = await Promise.all(ids.map(async (id) => {
    const status = await env.PHONE.get(env.PHONE.idFromName(id)).findPhoneStatus(accountId, true);
    return status === null ? null : toPhone(id, status);
  }));
  return phones.filter((phone) => phone !== null);
}

function toPhone(id: string, status: PhoneStatus): Phone {
  return {
    id,
    name: toPhoneName(id, status.deviceName),
    platform: status.platform ?? null,
    isConnected: status.isConnected,
    lastSeenAtMs: status.lastSeenMs,
    appVersion: status.appVersion,
    isOfferedToAgents: status.hidden !== true,
    refusals: status.refusals,
    agentsToDrop: status.agentsToDrop,
  };
}

async function findUsage(env: Env, accountId: string, nowMs: number): Promise<Usage> {
  const owner = env.OWNER.get(env.OWNER.idFromName(accountId));
  const [report, tier] = await Promise.all([owner.listUsage(nowMs), owner.findTier()]);
  const limits = env.LIMITS_ENABLED === "false" ? null : toUsageLimits(findTierLimits(tier, env));
  return buildUsage(report, limits, env.plans?.toName(tier) ?? null, nowMs);
}

function buildUsage({ day, month }: UsageReport, limits: UsageLimits | null, planName: string | null, nowMs: number): Usage {
  return {
    callsToday: day.requests,
    callsResetAtMs: toNextDayMs(nowMs),
    bytesThisMonth: month.bytes,
    bytesResetAtMs: toNextMonthMs(nowMs),
    limits,
    planName,
  };
}

export function toUsageLimits({ requestsPerDay, bytesPerMonth }: FairUseLimits): UsageLimits {
  return { callsPerDay: requestsPerDay, bytesPerMonth };
}
