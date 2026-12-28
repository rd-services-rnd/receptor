import { type Agent, PagePath, toAgentPath } from "../../../src/api/owner-api.ts";
import { PageLink } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { Empty } from "../controls/panel.tsx";
import { toCounted, toCountText } from "../controls/plain-list.ts";
import { StateMark } from "../controls/state-mark.tsx";
import { canDisconnect } from "./agent-listing.ts";
import { findAgentHost, hasLookalike, listAgentPhoneNames, toAgentName, toDistinctAgentName, toShortId } from "./agent-names.ts";
import { toAgentStateText } from "./agent-state.ts";
import { LastUsed, LastUsedLine, SignedInAt, SignedInLine } from "./agent-times.tsx";

interface Ticking {
  ticked: ReadonlySet<string>;
  onTick: (ticked: ReadonlySet<string>) => void;
}

interface AgentTableProps extends Ticking {
  agents: readonly Agent[];
  chosenId: string | null;
}

function toToggled(ticked: ReadonlySet<string>, id: string): ReadonlySet<string> {
  return new Set(ticked.has(id) ? [...ticked].filter((other) => other !== id) : [...ticked, id]);
}

export function toRowId(agentId: string): string {
  return `agent-${agentId}`;
}

export function AgentIdentity({ agent }: { agent: Agent }) {
  const { overview } = useOwner();
  const host = findAgentHost(agent);
  const isAlike = hasLookalike(agent, overview.agents);
  if (host === null && !isAlike) return null;
  return <span class="sub identity">{host !== null && <span class="host">{host}{isAlike && " · "}</span>}{isAlike && <span class="mono">{toShortId(agent.id)}</span>}</span>;
}

function AgentRow({ agent, isChosen, ticked, onTick }: Ticking & { agent: Agent; isChosen: boolean }) {
  const { overview, nowMs } = useOwner();
  const phones = listAgentPhoneNames(agent, overview).join(", ") || "None";
  return (
    <tr class={isChosen ? "row chosen" : "row"}>
      <td class="tick">
        <label><input type="checkbox" aria-label={`Select ${toDistinctAgentName(agent, overview.agents)}`} checked={ticked.has(agent.id)} disabled={!canDisconnect(agent)} onChange={() => onTick(toToggled(ticked, agent.id))} /></label>
      </td>
      <td class="main-cell">
        <PageLink to={isChosen ? PagePath.Agents : toAgentPath(agent.id)} id={toRowId(agent.id)} class="row-link" isCurrent={isChosen}>{toAgentName(agent)}</PageLink>
        <AgentIdentity agent={agent} />
        <span class="sub fold"><SignedInLine agent={agent} />{agent.phones.length > 0 && <> · {agent.phones.length === 1 ? phones : toCounted(agent.phones.length, "phone")}</>}</span>
      </td>
      <td><StateMark {...toAgentStateText(agent, overview, nowMs)} /><span class="sub fold"><LastUsedLine agent={agent} /></span></td>
      <td class="wide phones-cell">{phones}</td>
      <td class="wide when"><LastUsed agent={agent} /></td>
      <td class="wider when"><SignedInAt agent={agent} /></td>
      <td class="wide num">{toCountText(agent.callsToday)}</td>
    </tr>
  );
}

export function AgentTable({ agents, chosenId, ticked, onTick }: AgentTableProps) {
  const tickable = agents.filter(canDisconnect);
  const tickedShown = tickable.filter(({ id }) => ticked.has(id)).length;
  const isEveryTicked = tickable.length > 0 && tickedShown === tickable.length;
  const tickEvery = () => onTick(new Set(isEveryTicked ? [] : tickable.map(({ id }) => id)));
  if (agents.length === 0) return <div class="panel"><Empty title="No agents match"><p>Change the search or the filter.</p></Empty></div>;
  return (
    <div class="panel table-box">
      <table class="table">
        <caption class="unseen">Agents, most recently used first</caption>
        <thead>
          <tr>
            <th class="tick" scope="col"><label><input type="checkbox" aria-label="Select every agent shown" checked={isEveryTicked} indeterminate={tickedShown > 0 && !isEveryTicked} disabled={tickable.length === 0} onChange={tickEvery} /></label></th>
            <th scope="col">Agent</th><th scope="col">Status</th><th class="wide" scope="col">Phones</th><th class="wide" scope="col">Last used</th><th class="wider" scope="col">Signed in</th><th class="wide num" scope="col">Calls today</th>
          </tr>
        </thead>
        <tbody>{agents.map((agent) => <AgentRow key={agent.id} agent={agent} isChosen={agent.id === chosenId} ticked={ticked} onTick={onTick} />)}</tbody>
      </table>
    </div>
  );
}
