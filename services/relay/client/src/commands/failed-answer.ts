import { ApiError } from "../../../src/api/owner-api.ts";
import type { Answer } from "../api/owner-client.ts";
import type { Notice } from "../app/owner-context.ts";
import { Tone } from "../controls/tone.ts";

const REFUSAL_TEXT: Record<ApiError, readonly [string, string]> = {
  [ApiError.SignedOut]: ["You're signed out.", "Sign in again."],
  [ApiError.UnreadableRequest]: ["This page is out of date.", "Reload it, then try again."],
  [ApiError.UnknownPhone]: ["This phone isn't linked to your account any more.", "Nothing was changed."],
  [ApiError.UnknownAgent]: ["This agent isn't connected any more.", "Nothing was changed."],
  [ApiError.UnknownAgentPhone]: ["This agent doesn't use this phone any more.", "Nothing was changed."],
  [ApiError.UnknownSignIn]: ["This sign-in has already ended.", "Nothing was changed."],
  [ApiError.NotSetUp]: ["This can't be done from here.", "Do it in Receptor on the phone."],
};

export type FailedAnswer = Exclude<Answer<object>, { kind: "answered" }>;

export function toFailedNotice(answer: FailedAnswer): Notice {
  if (answer.kind === "unreachable") {
    return { tone: Tone.Problem, title: "No reply from Receptor.", lines: ["Check whether it changed, then try again."] };
  }
  const [title, line] = REFUSAL_TEXT[answer.error];
  return { tone: Tone.Problem, title, lines: [line] };
}

export function toReadFailureText(answer: FailedAnswer): string {
  if (answer.kind === "refused" && answer.error === ApiError.UnknownPhone) return "This phone isn't linked to your account any more.";
  return "No reply from Receptor. Check your internet connection, then try again.";
}
