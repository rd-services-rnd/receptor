import { type Agent, type AgentSignIn, AgentState, type Overview } from "../../../src/api/owner-api.ts";
import { DAY_MS } from "../time/time-text.ts";
import { findAgentHost, listAgentPhoneNames, toAgentName, toShortId } from "./agent-names.ts";

export enum AgentFilter {
  All = "all",
  SignedIn = "signed-in",
  SignedOut = "signed-out",
  Unfinished = "unfinished",
}

export const AGENT_FILTER_LABELS: Record<AgentFilter, string> = {
  [AgentFilter.All]: "All",
  [AgentFilter.SignedIn]: "Signed in",
  [AgentFilter.SignedOut]: "Signed out",
  [AgentFilter.Unfinished]: "Unfinished",
};

const STATES_BY_FILTER: Record<AgentFilter, readonly AgentState[]> = {
  [AgentFilter.All]: Object.values(AgentState),
  [AgentFilter.SignedIn]: [AgentState.SignedIn],
  [AgentFilter.SignedOut]: [AgentState.SignedOut],
  [AgentFilter.Unfinished]: [AgentState.SigningIn, AgentState.Ending],
};

const NEW_SIGN_IN_MS = DAY_MS;

export function isInFilter(agent: Agent, filter: AgentFilter): boolean {
  return STATES_BY_FILTER[filter].includes(agent.state);
}

export function sortByLastUse<T extends Agent | AgentSignIn>(agents: readonly T[]): T[] {
  return [...agents].sort((a, b) =>
    (b.lastUsedAtMs ?? 0) - (a.lastUsedAtMs ?? 0) || (b.signedInAtMs ?? 0) - (a.signedInAtMs ?? 0) || a.id.localeCompare(b.id));
}

function isFound(agent: Agent, overview: Pick<Overview, "phones">, query: string): boolean {
  const words = [toAgentName(agent), findAgentHost(agent) ?? "", toShortId(agent.id), ...listAgentPhoneNames(agent, overview), ...agent.phones.map(({ device }) => device)];
  return words.join("\n").toLowerCase().includes(query.trim().toLowerCase());
}

export function listShownAgents(overview: Pick<Overview, "phones" | "agents">, filter: AgentFilter, query: string): Agent[] {
  return sortByLastUse(overview.agents).filter((agent) => isInFilter(agent, filter) && isFound(agent, overview, query));
}

export function canAddPhone(agent: Agent, phoneId: string): boolean {
  return agent.state === AgentState.SignedIn && !agent.phones.some((place) => place.phoneId === phoneId);
}

export function canDisconnect({ state }: Agent): boolean {
  return state !== AgentState.Ending;
}

export function isUnused(agent: Agent, nowMs: number): boolean {
  if (agent.signedInAtMs === null || agent.lastUsedAtMs !== null || agent.callsToday > 0) return false;
  if (agent.state === AgentState.SignedOut) return true;
  return agent.state === AgentState.SignedIn && nowMs - agent.signedInAtMs > NEW_SIGN_IN_MS;
}

export function listPhoneAgents(agents: readonly Agent[], phoneId: string): Agent[] {
  return sortByLastUse(agents).filter(({ phones }) => phones.some((phone) => phone.phoneId === phoneId));
}

export function countUsedToday(agents: readonly Agent[]): number {
  return agents.filter(({ callsToday }) => callsToday > 0).length;
}
