import { Pane } from "../controls/pane.tsx";
import { Time, TimeForm } from "../controls/time.tsx";
import { toVisible } from "../controls/visible-text.ts";
import { useOwner } from "../app/owner-context.ts";
import { toFullText } from "../time/time-text.ts";
import { type AgentNames, findActorName } from "./agent-refs.ts";
import { findDetailText, isActionNamed, isOutcomeNamed, isOutcomeShown, type ReadEntry, toActionText, toOutcomeSentence } from "./entry-text.ts";

export function EntryPane({ entry, names, onClose }: { entry: ReadEntry; names: AgentNames; onClose: () => void }) {
  const { style } = useOwner();
  const { parts } = entry;
  const detail = findDetailText(entry, names);
  const actor = findActorName(entry, names);
  return (
    <Pane title={toActionText(entry)} about={<Time atMs={entry.ts} form={TimeForm.Relative} />} backText="All activity" onClose={onClose}>
      <div class="pane-sec">
        <dl class="facts">
          <dt>Time</dt><dd>{toFullText(entry.ts, style)}</dd>
          {actor !== null && <><dt>By</dt><dd>{actor}</dd></>}
          {isOutcomeShown(entry) && <><dt>Outcome</dt><dd>{toOutcomeSentence(entry)}</dd></>}
          {parts.facts.length > 0
            ? parts.facts.map(({ term, value }) => <><dt key={term}>{term}</dt><dd class="long-text">{toVisible(value)}</dd></>)
            : detail !== null && <><dt>Detail</dt><dd class="long-text">{detail}</dd></>}
          {parts.line !== null && <><dt>Command</dt><dd class="mono long-text">{toVisible(parts.line)}</dd></>}
          {!isActionNamed(entry) && <><dt>Recorded as</dt><dd class="mono">{toVisible(entry.action)}</dd></>}
          {entry.outcome !== "" && !isOutcomeNamed(entry) && <><dt>Recorded outcome</dt><dd class="mono">{toVisible(entry.outcome)}</dd></>}
        </dl>
      </div>
    </Pane>
  );
}
