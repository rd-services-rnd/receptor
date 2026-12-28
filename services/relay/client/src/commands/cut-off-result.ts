import { type AgentOutcome, type CutOffReply, type PhoneOutcome, PhoneResult } from "../../../src/api/owner-api.ts";
import { AgentExit } from "../agents/agent-exit.ts";
import type { Notice } from "../app/owner-context.ts";
import { toCounted, toListText } from "../controls/plain-list.ts";
import { Tone } from "../controls/tone.ts";

export type ToPhoneName = (phoneId: string) => string;

function toPendingLine({ result }: Pick<PhoneOutcome, "result">, phone: string, them: string): string | null {
  switch (result) {
    case PhoneResult.Done: return null;
    case PhoneResult.Offline: return `${phone} will drop ${them} when it's back online.`;
    case PhoneResult.NoAnswer: return `${phone} hasn't confirmed yet. Receptor keeps trying.`;
    case PhoneResult.NeedsUpdate: return `${phone} still lists ${them}. Update Receptor on ${phone} to clear ${them} from here.`;
    case PhoneResult.Refused:
    case PhoneResult.NotSetUp: return `${phone} still lists ${them}. Disconnect ${them} in Receptor on the phone.`;
  }
}

function buildNotice(reply: CutOffReply, cutOffTitle: string, them: string, toPhoneName: ToPhoneName): Notice {
  return { tone: Tone.Good, title: cutOffTitle, lines: reply.phones.flatMap((outcome) => toPendingLine(outcome, toPhoneName(outcome.phoneId), them) ?? []) };
}

export function toAgentCutOffNotice(reply: CutOffReply, agent: string, phones: readonly string[], toPhoneName: ToPhoneName, exit: AgentExit = AgentExit.Disconnect): Notice {
  if (exit === AgentExit.Remove) return buildNotice(reply, `Removed ${agent}.`, "it", toPhoneName);
  const place = phones.length === 0 ? "your phones" : toListText(phones, "or");
  return buildNotice(reply, `${agent} can't use ${place} any more.`, "it", toPhoneName);
}

export function toSignedOutNotice(reply: CutOffReply, agent: string, toPhoneName: ToPhoneName): Notice {
  return buildNotice(reply, `Signed out one ${agent} sign-in.`, agent, toPhoneName);
}

export function toDirectCutOffNotice(result: PhoneResult, agent: string, phone: string, exit: AgentExit = AgentExit.Disconnect): Notice {
  const isRemoval = exit === AgentExit.Remove;
  const pending = `${phone} hasn't ${isRemoval ? "removed" : "disconnected"} ${agent} yet.`;
  const failed = isRemoval ? `${agent} wasn't removed from ${phone}.` : `${agent} is still connected to ${phone}.`;
  switch (result) {
    case PhoneResult.Done: return { tone: Tone.Good, title: isRemoval ? `Removed ${agent} from ${phone}.` : `${agent} can't use ${phone} any more.`, lines: [] };
    case PhoneResult.Offline: return { tone: Tone.Attention, title: pending, lines: ["It will when it's back online."] };
    case PhoneResult.NoAnswer: return { tone: Tone.Attention, title: pending, lines: ["No reply from the phone. Receptor keeps trying."] };
    case PhoneResult.NeedsUpdate: return { tone: Tone.Problem, title: failed, lines: [`Update Receptor on ${phone} to do this from here.`] };
    case PhoneResult.Refused:
    case PhoneResult.NotSetUp: return { tone: Tone.Problem, title: failed, lines: [`Disconnect it in Receptor on ${phone}.`] };
  }
}

function toKeptDirectLine(result: PhoneResult, phone: string): string {
  const again = result === PhoneResult.Offline || result === PhoneResult.NoAnswer
    ? `Choose Disconnect every agent again when ${phone} is ${result === PhoneResult.Offline ? "connected" : "answering"}.`
    : `Disconnect them in Receptor on ${phone}.`;
  return `Agents connected another way, such as over Tailscale, may still have access. ${again}`;
}

export function toPhoneCutOffNotice(result: PhoneResult, phone: string): Notice {
  const pending = toPendingLine({ result }, phone, "them");
  if (pending === null) return { tone: Tone.Good, title: `No agent can use ${phone} any more.`, lines: [] };
  return { tone: Tone.Attention, title: `Agents that use your Receptor address can't use ${phone} any more.`, lines: [pending, toKeptDirectLine(result, phone)] };
}

function listPendingLines(cutOff: readonly AgentOutcome[], toPhoneName: ToPhoneName): string[] {
  const phoneIds = [...new Set(cutOff.flatMap(({ phones }) => phones.map(({ phoneId }) => phoneId)))];
  return phoneIds.flatMap((phoneId) => {
    const waiting = cutOff.flatMap(({ phones }) => phones).filter((outcome) => outcome.phoneId === phoneId && outcome.result !== PhoneResult.Done);
    const first = waiting[0];
    return first === undefined ? [] : toPendingLine(first, toPhoneName(phoneId), waiting.length === 1 ? "it" : `${waiting.length} of them`) ?? [];
  });
}

export function toManyCutOffNotice(outcomes: readonly AgentOutcome[], toAgentName: (agentId: string) => string, toPhoneName: ToPhoneName, exit: AgentExit = AgentExit.Disconnect): Notice {
  const cutOff = outcomes.filter(({ isCutOff }) => isCutOff);
  const kept = outcomes.filter(({ isFound, isCutOff }) => isFound && !isCutOff);
  const gone = outcomes.filter(({ isFound }) => !isFound);
  const goneLines = gone.length === 0 ? [] : [`${toListText(gone.map(({ agentId }) => toAgentName(agentId)), "and")} ${gone.length === 1 ? "isn't" : "aren't"} connected any more.`];
  const lines = [...goneLines, ...listPendingLines(cutOff, toPhoneName)];
  const isRemoval = exit === AgentExit.Remove;
  const title = isRemoval ? `Removed ${toCounted(cutOff.length, "agent")}.` : `${toCounted(cutOff.length, "agent")} can't use your phones any more.`;
  const nothing = isRemoval ? "Nothing was removed." : "Nothing was disconnected.";
  if (kept.length === 0) return cutOff.length === 0 ? { tone: Tone.Attention, title: nothing, lines } : { tone: Tone.Good, title, lines };
  const isOne = kept.length === 1;
  const still = `${toListText(kept.map(({ agentId }) => toAgentName(agentId)), "and")} ${isRemoval ? `${isOne ? "wasn't" : "weren't"} removed` : `${isOne ? "is" : "are"} still connected`}. Try again.`;
  if (cutOff.length === 0) return { tone: Tone.Problem, title: nothing, lines: [still, ...lines] };
  return { tone: Tone.Attention, title, lines: [still, ...lines] };
}
