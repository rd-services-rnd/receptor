import { type Agent, AgentState, type PhoneConnection } from "../../../src/api/owner-api.ts";
import { isSignedOutOnPhone } from "./connection-state.ts";

export enum AgentExit {
  Disconnect = "Disconnect",
  Remove = "Remove",
}

export const EXIT_BUSY_LABELS: Record<AgentExit, string> = { [AgentExit.Disconnect]: "Disconnecting…", [AgentExit.Remove]: "Removing…" };

export function toAgentExit({ state }: Pick<Agent, "state">): AgentExit {
  return state === AgentState.SignedIn ? AgentExit.Disconnect : AgentExit.Remove;
}

export function toManyExit(agents: readonly Agent[]): AgentExit {
  return agents.every((agent) => toAgentExit(agent) === AgentExit.Disconnect) ? AgentExit.Disconnect : AgentExit.Remove;
}

export function toPhoneExit(agent: Agent | null, connection: PhoneConnection | null, phoneId: string): AgentExit {
  const isSignedOutHere = connection === null ? agent?.phones.some((place) => place.phoneId === phoneId && place.isSignedOut) === true : isSignedOutOnPhone(connection);
  if (isSignedOutHere) return AgentExit.Remove;
  return agent === null ? AgentExit.Disconnect : toAgentExit(agent);
}
