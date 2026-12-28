import type { Agent, PhoneConnection } from "../../../src/api/owner-api.ts";
import { listPhoneAgents } from "../agents/agent-listing.ts";
import { UNNAMED_AGENT, toDistinctAgentName } from "../agents/agent-names.ts";
import { toVisible } from "../controls/visible-text.ts";

export interface PhoneAgentRow {
  key: string;
  name: string;
  agent: Agent | null;
  connection: PhoneConnection | null;
}

function getUsedMs({ connection, agent }: PhoneAgentRow): number {
  return connection === null ? agent?.lastUsedAtMs ?? 0 : connection.lastGoodCallMs ?? 0;
}

export function listPhoneAgentRows(agents: readonly Agent[], phoneId: string, connections: readonly PhoneConnection[] | null): PhoneAgentRow[] {
  const listed = (connections ?? []).map((connection): PhoneAgentRow => {
    const agent = agents.find(({ id }) => id === connection.agentId) ?? null;
    const name = agent === null ? toVisible(connection.name).trim() || UNNAMED_AGENT : toDistinctAgentName(agent, agents);
    return { key: connection.ref, name, agent, connection };
  });
  const listedIds = new Set(listed.map(({ agent }) => agent?.id));
  const unlisted = listPhoneAgents(agents, phoneId).filter(({ id }) => !listedIds.has(id)).map((agent): PhoneAgentRow => ({
    key: agent.id, name: toDistinctAgentName(agent, agents), agent, connection: null,
  }));
  return [...listed, ...unlisted].sort((a, b) => getUsedMs(b) - getUsedMs(a));
}
