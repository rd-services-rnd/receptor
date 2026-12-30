import { type Agent, AgentState, type Overview } from "../../../src/api/owner-api.ts";
import { type StateText, Tone } from "../controls/tone.ts";
import { toListText } from "../controls/plain-list.ts";
import { DAY_MS } from "../time/time-text.ts";
import { findPhoneNameById } from "./agent-names.ts";

const ENDS_SOON_MS = 3 * DAY_MS;

export function isWaitingForPhone({ state, phones }: Agent): boolean {
  return state === AgentState.SignedIn && phones.length === 0;
}

export function isEndingSoon(agent: Agent, nowMs: number): boolean {
  const { state, signInEndsAtMs } = agent;
  return state === AgentState.SignedIn && !isWaitingForPhone(agent) && signInEndsAtMs !== null && signInEndsAtMs - nowMs < ENDS_SOON_MS;
}

export function listSignedOutPhoneNames(agent: Agent, overview: Pick<Overview, "phones">): string[] {
  return agent.phones.filter(({ isSignedOut }) => isSignedOut).map(({ phoneId }) => findPhoneNameById(overview, phoneId));
}

export function toAgentStateText(agent: Agent, overview: Pick<Overview, "phones">, nowMs: number): StateText {
  switch (agent.state) {
    case AgentState.Ending: return { tone: Tone.Attention, word: "Disconnecting" };
    case AgentState.SigningIn: return { tone: Tone.Quiet, word: "Sign-in not finished" };
    case AgentState.SignedOut: return { tone: Tone.Problem, word: "Signed out" };
    case AgentState.SignedIn: {
      if (isWaitingForPhone(agent)) return { tone: Tone.Attention, word: "Waiting for a phone" };
      const signedOut = listSignedOutPhoneNames(agent, overview);
      if (signedOut.length > 0) return { tone: Tone.Attention, word: `Signed out on ${toListText(signedOut, "and")}` };
      return isEndingSoon(agent, nowMs) ? { tone: Tone.Attention, word: "Sign-in ends soon" } : { tone: Tone.Good, word: "Signed in" };
    }
  }
}

export function toEndingText(agent: Agent, overview: Pick<Overview, "phones">): string {
  if (agent.endingPhoneIds.length === 0) return "It can't use your phones any more.";
  const connected = agent.endingPhoneIds.filter((id) => overview.phones.some((phone) => phone.id === id && phone.isConnected));
  const names = agent.endingPhoneIds.map((id) => findPhoneNameById(overview, id));
  const start = `It can't use your phones any more. ${toListText(names, "and")} still ${names.length === 1 ? "has" : "have"} to drop it`;
  return connected.length === agent.endingPhoneIds.length ? `${start}.` : `${start}, and ${names.length === 1 ? "is" : "some are"} disconnected.`;
}
