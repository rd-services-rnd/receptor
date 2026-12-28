import type { Agent } from "../../../src/api/owner-api.ts";
import type { AgentExit } from "../agents/agent-exit.ts";
import { listAgentPhoneNames, toDistinctAgentName } from "../agents/agent-names.ts";
import { LastUsedLine, SignedInLine } from "../agents/agent-times.tsx";
import { useOwner } from "../app/owner-context.ts";

export function DisconnectList({ agents, exit }: { agents: readonly Agent[]; exit: AgentExit }) {
  const { overview } = useOwner();
  return (
    <ul class="disconnect-list" tabIndex={0} aria-label={`Agents to ${exit.toLowerCase()}`}>
      {agents.map((agent) => (
        <li key={agent.id}>
          <span class="name">{toDistinctAgentName(agent, overview.agents)}</span>
          <span class="sub"><SignedInLine agent={agent} /> · <LastUsedLine agent={agent} /></span>
          <span class="sub">{listAgentPhoneNames(agent, overview).join(", ") || "No phones"}</span>
        </li>
      ))}
    </ul>
  );
}
