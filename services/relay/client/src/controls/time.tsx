import { useOwner } from "../app/owner-context.ts";
import { toDateClockPhrase, toDateClockText, toDateText, toFullText, toPastPhrase, toPastText, toResetText } from "../time/time-text.ts";

export enum TimeForm {
  Relative = "relative",
  InSentence = "in-sentence",
  Day = "day",
  Moment = "moment",
  MomentInSentence = "moment-in-sentence",
  Reset = "reset",
}

const TEXT_BY_FORM = { [TimeForm.Relative]: toPastText, [TimeForm.InSentence]: toPastPhrase, [TimeForm.Day]: toDateText, [TimeForm.Moment]: toDateClockText, [TimeForm.MomentInSentence]: toDateClockPhrase, [TimeForm.Reset]: toResetText };

export function Time({ atMs, form = TimeForm.Relative }: { atMs: number; form?: TimeForm }) {
  const { nowMs, style } = useOwner();
  const full = toFullText(atMs, style);
  return <time dateTime={new Date(atMs).toISOString()} title={full}>{TEXT_BY_FORM[form](atMs, nowMs, style)}<span class="unseen">, {full}</span></time>;
}
