import { type Phone, PhoneReadFailure } from "../../../src/api/owner-api.ts";
import type { ReadProblem } from "../api/phone-read.ts";

export interface ProblemText {
  text: string;
  canTryAgain: boolean;
}

export enum PhoneList {
  Agents = "agents",
  Activity = "Activity",
}

export function toReadProblemText(problem: ReadProblem, phone: Phone, name: string, list: PhoneList): ProblemText {
  if (problem.kind === "relay") return { text: problem.text, canTryAgain: true };
  switch (problem.reason) {
    case PhoneReadFailure.Offline: return { text: `${name} is disconnected.`, canTryAgain: true };
    case PhoneReadFailure.NoAnswer: return { text: `No reply from ${name}.`, canTryAgain: true };
    case PhoneReadFailure.NeedsUpdate: return phone.platform === "ios"
      ? { text: `Receptor on iPhone doesn't share its ${list} here yet.`, canTryAgain: false }
      : { text: `Update Receptor on ${name} to see its ${list} here.`, canTryAgain: false };
    case PhoneReadFailure.Private: return { text: `Open Receptor on ${name} to see its ${list}.`, canTryAgain: false };
    case PhoneReadFailure.TooManyReads: return { text: `${name} was asked too often. Try again in a minute.`, canTryAgain: true };
    case PhoneReadFailure.Unreadable: return { text: `Couldn't read the reply from ${name}.`, canTryAgain: true };
  }
}
