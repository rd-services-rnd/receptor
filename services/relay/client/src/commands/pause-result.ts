import { type PhoneOutcome, PhoneResult } from "../../../src/api/owner-api.ts";
import type { Notice } from "../app/owner-context.ts";
import { toListText } from "../controls/plain-list.ts";
import { Tone } from "../controls/tone.ts";

export function toPauseNotice(result: PhoneResult, phone: string, agent: string | null): Notice {
  const what = agent ?? "Receptor";
  switch (result) {
    case PhoneResult.Done: return { tone: Tone.Good, title: `Paused ${what} on ${phone}.`, lines: [`Resume it in Receptor on ${phone}.`] };
    case PhoneResult.Offline: return { tone: Tone.Problem, title: `${phone} is disconnected, so nothing was paused.`, lines: ["Try again when it's connected."] };
    case PhoneResult.NoAnswer: return { tone: Tone.Attention, title: `No reply from ${phone}.`, lines: [`${what} may have paused. Check Receptor on ${phone}.`] };
    case PhoneResult.Refused: return { tone: Tone.Problem, title: `${phone} didn't pause ${what}.`, lines: [`Pause it in Receptor on ${phone}.`] };
    case PhoneResult.NotSetUp: return { tone: Tone.Problem, title: `${what} can't be paused from here.`, lines: [`Pause it in Receptor on ${phone}.`] };
    case PhoneResult.NeedsUpdate: return { tone: Tone.Problem, title: "Nothing was paused.", lines: [`Update Receptor on ${phone} to do this from here.`] };
  }
}

const UNPAUSED_LINES: Record<Exclude<PhoneResult, PhoneResult.Done>, (phones: string, isOne: boolean) => string> = {
  [PhoneResult.Offline]: (phones, isOne) => `${phones} ${isOne ? "is disconnected and wasn't" : "are disconnected and weren't"} paused.`,
  [PhoneResult.NoAnswer]: (phones) => `No reply from ${phones}. Check Receptor on the phone.`,
  [PhoneResult.Refused]: (phones, isOne) => `${phones} didn't pause. Pause Receptor on the phone${isOne ? "" : "s"}.`,
  [PhoneResult.NeedsUpdate]: (phones, isOne) => `${phones} ${isOne ? "wasn't" : "weren't"} paused. Update Receptor on the phone${isOne ? "" : "s"} to do this from here.`,
  [PhoneResult.NotSetUp]: (phones) => `${phones} can't be paused from here. Pause Receptor on the phone.`,
};

export function toPauseEveryNotice(outcomes: readonly PhoneOutcome[], toPhoneName: (phoneId: string) => string): Notice {
  const listNames = (result: PhoneResult) => outcomes.filter((outcome) => outcome.result === result).map(({ phoneId }) => toPhoneName(phoneId));
  const paused = listNames(PhoneResult.Done);
  const unpaused = [PhoneResult.Offline, PhoneResult.NoAnswer, PhoneResult.Refused, PhoneResult.NeedsUpdate, PhoneResult.NotSetUp] as const;
  const lines = unpaused.flatMap((result) => {
    const names = listNames(result);
    return names.length === 0 ? [] : [UNPAUSED_LINES[result](toListText(names, "and"), names.length === 1)];
  });
  if (paused.length === 0) return { tone: Tone.Problem, title: "No phone confirmed the pause.", lines };
  const resume = `Resume Receptor on ${paused.length === 1 ? "the phone" : "each phone"} to use ${paused.length === 1 ? "it" : "them"} again.`;
  return { tone: lines.length === 0 ? Tone.Good : Tone.Attention, title: `Paused Receptor on ${toListText(paused, "and")}.`, lines: [...lines, resume] };
}
