import { type Agent, PagePath, toAgentPath } from "../../../src/api/owner-api.ts";
import { PageLink } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { Panel } from "../controls/panel.tsx";
import { toCountText } from "../controls/plain-list.ts";
import { StateMark } from "../controls/state-mark.tsx";
import { sortByLastUse } from "./agent-listing.ts";
import { listAgentPhoneNames, toAgentName } from "./agent-names.ts";
import { toAgentStateText } from "./agent-state.ts";
import { AgentIdentity } from "./agent-table.tsx";
import { LastUsed, LastUsedLine } from "./agent-times.tsx";

const SUMMARY_AGENTS_MAX = 8;

function SummaryRow({ agent }: { agent: Agent }) {
  const { overview, nowMs } = useOwner();
  return (
    <tr class="row">
      <td class="main-cell"><PageLink to={toAgentPath(agent.id)} class="row-link">{toAgentName(agent)}</PageLink><AgentIdentity agent={agent} /></td>
      <td><StateMark {...toAgentStateText(agent, overview, nowMs)} /><span class="sub fold"><LastUsedLine agent={agent} /></span></td>
      <td class="wide phones-cell">{listAgentPhoneNames(agent, overview).join(", ") || "None"}</td>
      <td class="wide when"><LastUsed agent={agent} /></td>
      <td class="wide num">{toCountText(agent.callsToday)}</td>
    </tr>
  );
}

export function AgentSummary() {
  const { overview } = useOwner();
  const shown = sortByLastUse(overview.agents).slice(0, SUMMARY_AGENTS_MAX);
  const isPart = shown.length < overview.agents.length;
  const all = <PageLink to={PagePath.Agents}>All agents</PageLink>;
  return (
    <Panel title="Agents" about="Most recently used first" end={all} foot={isPart ? `Showing ${shown.length} of ${toCountText(overview.agents.length)}.` : undefined}>
      <div class="table-box">
        <table class="table">
          <caption class="unseen">Agents, most recently used first</caption>
          <thead><tr><th scope="col">Agent</th><th scope="col">Status</th><th class="wide" scope="col">Phones</th><th class="wide" scope="col">Last used</th><th class="wide num" scope="col">Calls today</th></tr></thead>
          <tbody>{shown.map((agent) => <SummaryRow key={agent.id} agent={agent} />)}</tbody>
        </table>
      </div>
    </Panel>
  );
}
