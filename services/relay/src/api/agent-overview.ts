import type { Env } from "../env.ts";
import { type AppIdentity, type ClientDocuments, findAppIdentity } from "../gateway/app-identity.ts";
import type { SetSummary } from "../sets/set-lifecycle.ts";
import { SetPhase } from "../sets/set-record.ts";
import { toUtcDate } from "../usage/meter.ts";
import { type Agent, AgentState } from "./owner-api.ts";
import { findReadableSummary } from "./readable-summary.ts";

const STATES: Record<SetPhase, AgentState> = {
  [SetPhase.SigningIn]: AgentState.SigningIn,
  [SetPhase.SignedIn]: AgentState.SignedIn,
  [SetPhase.Waiting]: AgentState.SignedIn,
  [SetPhase.SignedOut]: AgentState.SignedOut,
  [SetPhase.Ending]: AgentState.Ending,
};

export async function listAgents(env: Env, accountId: string, documents: ClientDocuments, nowMs: number): Promise<Agent[]> {
  const owner = env.OWNER.get(env.OWNER.idFromName(accountId));
  const [ids, accountPhoneIds] = await Promise.all([owner.listAgentSets(), owner.listPhones()]);
  const agents = await Promise.all(ids.map(async (id) => {
    const summary = await findReadableSummary(env, id, accountId);
    return summary === null ? null : toAgent(id, summary, await findAppIdentity(summary.clientId, null, documents), accountPhoneIds, nowMs);
  }));
  return agents.filter((agent) => agent !== null);
}

function toAgent(id: string, summary: SetSummary, app: AppIdentity, accountPhoneIds: string[], nowMs: number): Agent {
  const { phase, phaseEndsAtMs, dayCalls } = summary;
  const phones = summary.members.map(({ phoneId, device, isSignedOut }) => ({ phoneId, device, isSignedOut: isSignedOut || !accountPhoneIds.includes(phoneId) }));
  const isLeftByEveryPhone = phase === SetPhase.SignedIn && phones.length > 0 && phones.every(({ isSignedOut }) => isSignedOut);
  return {
    id,
    appName: summary.appName ?? app.name,
    appHost: app.host,
    state: isLeftByEveryPhone ? AgentState.SignedOut : STATES[phase],
    signedInAtMs: summary.signedInAtMs,
    signInEndsAtMs: isLeftByEveryPhone || phase === SetPhase.Ending || phase === SetPhase.SignedOut ? null : phaseEndsAtMs,
    lastUsedAtMs: summary.lastUsedAtMs,
    callsToday: dayCalls?.date === toUtcDate(nowMs) ? dayCalls.count : 0,
    phones,
    signIns: summary.signIns,
    endingPhoneIds: summary.endings.map(({ phoneId }) => phoneId),
  };
}
