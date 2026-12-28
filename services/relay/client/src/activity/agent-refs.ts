import type { ActivityEntry, Overview, PhoneConnection } from "../../../src/api/owner-api.ts";
import { toShortId, isDrawnAlike, isReservedName, OWNER_NAME, RECEPTOR_NAME, toDistinctAgentName } from "../agents/agent-names.ts";
import { toVisible } from "../controls/visible-text.ts";
import { CONNECTION_REF } from "../../../src/owner/connection-ref.ts";
import { type TimeStyle, toDateClockText, toDateText } from "../time/time-text.ts";

const OWNER_ACTOR = "owner";
const RECEPTOR_ACTORS: readonly string[] = ["system", "runtime"];

export type AgentNames = ReadonlyMap<string, string>;

export function isAgentRef(ref: string | null): ref is string {
  return ref !== null && CONNECTION_REF.test(ref) && ref !== OWNER_ACTOR && !RECEPTOR_ACTORS.includes(ref);
}

function toConnectionName(connection: PhoneConnection, connections: readonly PhoneConnection[], nowMs: number, style: TimeStyle): string {
  const name = toVisible(connection.name);
  const sameNamed = connections.filter((other) => other.ref !== connection.ref && isDrawnAlike(other.name, connection.name));
  const { signedInMs } = connection;
  if (isReservedName(name)) return `${name} (${toShortId(connection.ref)})`;
  if (sameNamed.length === 0 || signedInMs === null) return name;
  const day = toDateText(signedInMs, nowMs, style);
  const isDayShared = sameNamed.some((other) => other.signedInMs !== null && toDateText(other.signedInMs, nowMs, style) === day);
  return `${name} (signed in ${isDayShared ? toDateClockText(signedInMs, nowMs, style) : day})`;
}

export function buildAgentNames(overview: Pick<Overview, "agents">, connections: readonly PhoneConnection[], nowMs: number, style: TimeStyle): AgentNames {
  const names = new Map<string, string>();
  for (const connection of connections) {
    if (connection.name.trim() !== "") names.set(connection.ref, toConnectionName(connection, connections, nowMs, style));
  }
  for (const agent of overview.agents) {
    for (const { ref } of connections.filter(({ agentId }) => agentId === agent.id)) names.set(ref, toDistinctAgentName(agent, overview.agents));
  }
  return names;
}

export function toActorName(actor: string, names: AgentNames): string {
  if (actor === OWNER_ACTOR) return OWNER_NAME;
  if (RECEPTOR_ACTORS.includes(actor)) return RECEPTOR_NAME;
  const name = names.get(actor);
  if (name !== undefined) return name;
  return isAgentRef(actor) ? `Another agent (${toShortId(actor)})` : toVisible(actor);
}

export function findActorName({ connection }: Pick<ActivityEntry, "connection">, names: AgentNames): string | null {
  return connection === null ? null : toActorName(connection, names);
}
