import { Time, TimeForm } from "../controls/time.tsx";
import { toVisible } from "../controls/visible-text.ts";
import { type AgentNames, findActorName } from "./agent-refs.ts";
import { findDetailText, isOutcomeShown, isPrivate, type ReadEntry, toActionText, toOutcomeText } from "./entry-text.ts";
import { REFUSED_RULE } from "../../../src/activity/activity-tabs.ts";
import { matchesRule } from "./tab-rule.ts";

const PROBLEM_OUTCOMES: readonly string[] = ["Failed", "Something went wrong", "Timed out", "Wrong command", "Didn't finish"];

interface ActivityTableProps {
  entries: readonly ReadEntry[];
  names: AgentNames;
  chosenSeq: number | null;
  onChoose: (seq: number | null) => void;
}

export function toEntryId(seq: number): string {
  return `entry-${seq}`;
}

function OutcomeText({ entry }: { entry: ReadEntry }) {
  if (!isOutcomeShown(entry)) return null;
  const text = toOutcomeText(entry);
  const isProblem = matchesRule(entry, REFUSED_RULE) || PROBLEM_OUTCOMES.includes(text);
  return <span class={isProblem ? "outcome danger" : "outcome"}>{text}</span>;
}

function EntryRow({ entry, names, isChosen, onChoose }: Omit<ActivityTableProps, "entries" | "chosenSeq"> & { entry: ReadEntry; isChosen: boolean }) {
  const detail = findDetailText(entry, names);
  const command = detail === null && entry.parts.line !== null ? toVisible(entry.parts.line) : null;
  return (
    <tr class={isChosen ? "row chosen" : "row"}>
      <td class="when time-cell"><Time atMs={entry.ts} form={TimeForm.Moment} /></td>
      <td class="main-cell"><button type="button" id={toEntryId(entry.seq)} class="row-link" aria-expanded={isChosen} onClick={() => onChoose(isChosen ? null : entry.seq)}>{toActionText(entry)}</button><span class="sub fold">{findActorName(entry, names) ?? detail}{isOutcomeShown(entry) && <> · <OutcomeText entry={entry} /></>}</span></td>
      <td class="wide actor-cell">{findActorName(entry, names)}</td>
      <td class={isPrivate(entry) ? "wide detail-cell none" : "wide detail-cell"}>{command === null ? detail : <span class="mono">{command}</span>}</td>
      <td class="wide when"><OutcomeText entry={entry} /></td>
    </tr>
  );
}

export function ActivityTable({ entries, names, chosenSeq, onChoose }: ActivityTableProps) {
  const onKeyDown = (event: KeyboardEvent) => {
    const step = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0;
    if (step === 0 || !(event.target instanceof HTMLButtonElement)) return;
    event.preventDefault();
    const at = entries.findIndex(({ seq }) => toEntryId(seq) === (event.target as HTMLElement).id);
    const next = entries[at + step];
    if (next !== undefined) document.getElementById(toEntryId(next.seq))?.focus();
  };
  return (
    <div class="table-box">
      <table class="table activity-table" onKeyDown={onKeyDown}>
        <caption class="unseen">Activity, newest first</caption>
        <thead><tr><th scope="col">Time</th><th scope="col">What happened</th><th class="wide" scope="col">By</th><th class="wide" scope="col">Detail</th><th class="wide" scope="col">Outcome</th></tr></thead>
        <tbody>{entries.map((entry) => <EntryRow key={entry.seq} entry={entry} names={names} isChosen={entry.seq === chosenSeq} onChoose={onChoose} />)}</tbody>
      </table>
    </div>
  );
}
