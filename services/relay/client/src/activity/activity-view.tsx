import { useMemo, useState } from "preact/hooks";
import { ACTIVITY_TABS } from "../../../src/activity/activity-tabs.ts";
import type { Phone, PhoneConnection } from "../../../src/api/owner-api.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { useOwner } from "../app/owner-context.ts";
import { Button, ButtonLook } from "../controls/button.tsx";
import { FilterButtons, SearchField, SelectField } from "../controls/filters.tsx";
import { Empty, Panel, Skeleton } from "../controls/panel.tsx";
import { toCounted, toCountText } from "../controls/plain-list.ts";
import { ReadLine } from "../phones/read-line.tsx";
import { PhoneList } from "../phones/read-problem.ts";
import { type ActivityReader, useActivity } from "./activity-reader.ts";
import { ActivityTable, toEntryId } from "./activity-table.tsx";
import { buildAgentNames, toActorName } from "./agent-refs.ts";
import { listEntryAgents, listShownEntries } from "./entry-filter.ts";
import { EntryPane } from "./entry-pane.tsx";

const EVERY_AGENT = "";

function ActivityFoot({ reader, shownCount, onNewest }: { reader: ActivityReader; shownCount: number; onNewest: () => void }) {
  const { value, isReadingOlder, readOlder } = reader;
  if (value === null) return null;
  const count = value.entries.length;
  return (
    <>
      <span role="status">{shownCount === count ? `${toCounted(count, "entry", "entries")}${value.hasMore ? " loaded" : ""}.` : `${toCountText(shownCount)} of ${toCountText(count)} loaded entries.`}</span>
      {value.hasMore && <Button isBusy={isReadingOlder} onPress={() => void readOlder()}>{isReadingOlder ? "Loading…" : "Load more"}</Button>}
      {value.pages > 1 && <Button look={ButtonLook.Quiet} onPress={onNewest}>Back to newest</Button>}
    </>
  );
}

export function ActivityView({ phone, connections }: { phone: Phone; connections: readonly PhoneConnection[] }) {
  const { overview, nowMs, style } = useOwner();
  const reader = useActivity(phone.id, phone.isConnected);
  const [tabKey, setTabKey] = useState(ACTIVITY_TABS[0]?.key ?? "");
  const [actor, setActor] = useState(EVERY_AGENT);
  const [query, setQuery] = useState("");
  const [chosenSeq, setChosenSeq] = useState<number | null>(null);
  const names = useMemo(() => buildAgentNames(overview, connections, nowMs, style), [overview, connections]);
  const entries = reader.value?.entries ?? [];
  const tab = ACTIVITY_TABS.find(({ key }) => key === tabKey) ?? ACTIVITY_TABS[0];
  const shown = listShownEntries(entries, { rule: tab?.rule ?? { kind: "every" }, actor: actor === EVERY_AGENT ? null : actor, query }, names);
  const chosen = shown.find(({ seq }) => seq === chosenSeq) ?? null;
  const actors = [{ value: EVERY_AGENT, text: "All agents" }, ...listEntryAgents(entries).map((ref) => ({ value: ref, text: toActorName(ref, names) }))];
  const closePane = () => {
    setChosenSeq(null);
    if (chosenSeq !== null) requestAnimationFrame(() => document.getElementById(toEntryId(chosenSeq))?.focus());
  };
  const goToNewest = () => {
    setChosenSeq(null);
    void reader.read();
    document.getElementById("page-title")?.scrollIntoView({ block: "center" });
  };
  const isEmpty = entries.length === 0;
  return (
    <div class={chosen === null ? "split" : "split has-pane"}>
      <div class="split-list">
        {!isEmpty && (
          <div class="toolbar">
            <SearchField label="Find in Activity" value={query} onChange={setQuery} />
            <FilterButtons label="Show" choices={ACTIVITY_TABS} chosen={tabKey} onChoose={setTabKey} />
            <SelectField label="Agent" options={actors} value={actor} onChange={setActor} />
          </div>
        )}
        <Panel title="Activity" about={<ReadLine phone={phone} reader={reader} list={PhoneList.Activity} relayText="Activity is kept on the phone." />} foot={isEmpty ? undefined : <ActivityFoot reader={reader} shownCount={shown.length} onNewest={goToNewest} />}>
          {isEmpty && (reader.isReading
            ? <Skeleton rows={8} label={`Reading Activity from ${toPhoneName(phone)}`} />
            : <Empty title={reader.value === null ? "Activity can't be shown right now" : "Nothing in Activity yet"}>{!phone.isConnected && <p>It shows here when {toPhoneName(phone)} is connected. You can also open Activity in Receptor on the phone.</p>}</Empty>)}
          {!isEmpty && (shown.length === 0 ? <Empty title="No entries match"><p>Change the search or the filters, or load more.</p></Empty> : <ActivityTable entries={shown} names={names} chosenSeq={chosenSeq} onChoose={setChosenSeq} />)}
        </Panel>
      </div>
      {chosen !== null && <EntryPane key={chosen.seq} entry={chosen} names={names} onClose={closePane} />}
    </div>
  );
}
