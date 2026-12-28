import { useState } from "preact/hooks";
import { PagePath } from "../../../src/api/owner-api.ts";
import { goTo, PageLink } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { Page } from "../app/page.tsx";
import { AgentFilter, isUnused, listShownAgents } from "./agent-listing.ts";
import { toDistinctAgentName } from "./agent-names.ts";
import { AgentPane } from "./agent-pane.tsx";
import { AgentTable, toRowId } from "./agent-table.tsx";
import { AgentToolbar, SelectionBar } from "./agent-toolbar.tsx";
import { ConnectAgent } from "./connect-agent.tsx";
import { MissingAgentPane } from "./missing-agent-pane.tsx";

function NoAgents() {
  const { overview } = useOwner();
  if (!overview.hasAgents) return <div class="content"><div class="panel empty"><p class="what">Agents aren't listed here</p><p>Open a phone to see the agents on it.</p><p><PageLink to={PagePath.Phones} class="btn">All phones</PageLink></p></div></div>;
  return <div class="content">{overview.phones.length === 0
    ? <div class="panel empty"><p class="what">No phones linked yet</p><p>Link a phone first. Then connect an agent to it.</p><p><PageLink to={PagePath.LinkPhone} class="btn ink">Link a phone</PageLink></p></div>
    : <ConnectAgent />}</div>;
}

export function AgentsPage({ agentId }: { agentId: string | null }) {
  const { overview, nowMs } = useOwner();
  const [filter, setFilter] = useState(AgentFilter.All);
  const [query, setQuery] = useState("");
  const [ticked, setTicked] = useState<ReadonlySet<string>>(new Set());
  const { agents } = overview;
  const chosen = agents.find(({ id }) => id === agentId) ?? null;
  const shown = listShownAgents(overview, filter, query);
  const tickedAgents = agents.filter(({ id }) => ticked.has(id));
  const unused = agents.filter((agent) => isUnused(agent, nowMs));
  const closePane = () => {
    goTo(PagePath.Agents);
    requestAnimationFrame(() => document.getElementById(toRowId(agentId ?? ""))?.focus());
  };
  const tickUnused = () => {
    setFilter(AgentFilter.All);
    setQuery("");
    setTicked(new Set(unused.map(({ id }) => id)));
  };
  const crumb = agentId === null ? undefined : <PageLink to={PagePath.Agents}>Agents</PageLink>;
  const title = agentId === null ? "Agents" : chosen === null ? "Agent not found" : toDistinctAgentName(chosen, agents);
  if (agents.length === 0 && agentId === null) return <Page title={title}><NoAgents /></Page>;
  return (
    <Page title={title} crumb={crumb}>
      <div class={agentId === null ? "split" : "split has-pane"}>
        <div class="split-list">
          <AgentToolbar agents={agents} filter={filter} query={query} unusedCount={unused.length} onFilter={setFilter} onQuery={setQuery} onTickUnused={tickUnused} />
          {tickedAgents.length > 0 && <SelectionBar agents={tickedAgents} isOnlyUnused={tickedAgents.every((agent) => isUnused(agent, nowMs))} onClear={() => setTicked(new Set())} />}
          <AgentTable agents={shown} chosenId={agentId} ticked={ticked} onTick={setTicked} />
        </div>
        {agentId !== null && (chosen === null ? <MissingAgentPane onClose={closePane} /> : <AgentPane key={chosen.id} agent={chosen} onClose={closePane} />)}
      </div>
    </Page>
  );
}
