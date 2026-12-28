import type { Agent } from "../../../src/api/owner-api.ts";
import { useOwner } from "../app/owner-context.ts";
import { buildDisconnectManyQuestion } from "../commands/owner-questions.tsx";
import { Button, ButtonLook } from "../controls/button.tsx";
import { FilterButtons, SearchField } from "../controls/filters.tsx";
import { toCounted } from "../controls/plain-list.ts";
import { toManyExit } from "./agent-exit.ts";
import { AGENT_FILTER_LABELS, AgentFilter, isInFilter } from "./agent-listing.ts";

interface AgentToolbarProps {
  agents: readonly Agent[];
  filter: AgentFilter;
  query: string;
  unusedCount: number;
  onFilter: (filter: AgentFilter) => void;
  onQuery: (query: string) => void;
  onTickUnused: () => void;
}

export function AgentToolbar({ agents, filter, query, unusedCount, onFilter, onQuery, onTickUnused }: AgentToolbarProps) {
  const choices = Object.values(AgentFilter)
    .map((key) => ({ key, label: AGENT_FILTER_LABELS[key], count: agents.filter((agent) => isInFilter(agent, key)).length }))
    .filter(({ key, count }) => key === AgentFilter.All || key === filter || count > 0);
  return (
    <div class="toolbar">
      <SearchField label="Find an agent" value={query} onChange={onQuery} />
      <FilterButtons label="Show" choices={choices} chosen={filter} onChoose={onFilter} />
      {unusedCount > 0 && <span class="toolbar-end"><Button onPress={onTickUnused}>Select {unusedCount} unused</Button></span>}
    </div>
  );
}

export function SelectionBar({ agents, isOnlyUnused, onClear }: { agents: readonly Agent[]; isOnlyUnused: boolean; onClear: () => void }) {
  const { overview, askFirst } = useOwner();
  return (
    <div class="selection" role="region" aria-label="Selected agents">
      <p aria-live="polite"><strong>{toCounted(agents.length, "agent")} selected</strong>{isOnlyUnused && <span class="sub"> Never used. Signed out, or signed in over a day ago.</span>}</p>
      <Button look={ButtonLook.Quiet} onPress={onClear}>Clear selection</Button>
      <Button look={ButtonLook.Danger} onPress={() => askFirst(buildDisconnectManyQuestion(agents, overview, onClear))}>{toManyExit(agents)}…</Button>
    </div>
  );
}
