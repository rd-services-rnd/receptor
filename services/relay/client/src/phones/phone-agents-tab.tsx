import { AgentState, PagePath, type Phone } from "../../../src/api/owner-api.ts";
import { canAddPhone } from "../agents/agent-listing.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { ConnectAgent } from "../agents/connect-agent.tsx";
import type { PhoneReader } from "../api/phone-read.ts";
import { PageLink } from "../app/navigation.tsx";
import { type Question, useOwner } from "../app/owner-context.ts";
import { Panel } from "../controls/panel.tsx";
import type { PhoneAgentRow } from "./phone-agent-rows.ts";
import { PhoneAgentRowView } from "./phone-agent-row.tsx";
import { withReadAfter } from "./read-after.ts";
import { ReadLine } from "./read-line.tsx";
import { PhoneList } from "./read-problem.ts";

export function hasAgentList(phone: Phone, reader: PhoneReader<object>): boolean {
  return phone.isConnected && reader.value !== null && reader.problem === null;
}

const CHECK_PHONE = "Open Receptor and check Agents on the phone for the full list.";

export function PhoneAgentsTab({ phone, reader, rows }: { phone: Phone; reader: PhoneReader<object>; rows: readonly PhoneAgentRow[] }) {
  const { overview, askFirst } = useOwner();
  const ask = (question: Question) => askFirst(withReadAfter(question, reader));
  const isRead = rows.some(({ connection }) => connection !== null);
  const hasUnknown = rows.some(({ agent }) => agent === null);
  const awaitingReply = reader.isReading || (phone.isConnected && reader.value === null && reader.problem === null);
  if (rows.length === 0 && !awaitingReply) {
    const canAdd = overview.agents.some((agent) => canAddPhone(agent, phone.id));
    const canReconnect = overview.agents.some((agent) => agent.state === AgentState.SignedOut);
    return (
      <div class="content">
        <Panel title="Agents" about={<ReadLine phone={phone} reader={reader} list={PhoneList.Agents} />}>
          <div class="empty">
            {hasAgentList(phone, reader)
              ? <p class="what">No agent uses {toPhoneName(phone)} yet</p>
              : <>
                <p class="what">{overview.hasAgents ? "No agents through your Receptor address" : "Agent list unavailable"}</p>
                <p>{CHECK_PHONE}</p>
              </>}
            {canAdd
              ? <p>Open a signed-in agent and choose Add a phone. <PageLink to={PagePath.Agents}>All agents</PageLink></p>
              : canReconnect && <p>Reconnect the agent in your AI app before adding this phone.</p>}
          </div>
        </Panel>
        <ConnectAgent />
      </div>
    );
  }
  return (
    <div class="content">
      <Panel title="Agents" about={<ReadLine phone={phone} reader={reader} list={PhoneList.Agents} />}
        foot={!hasAgentList(phone, reader) && !awaitingReply ? CHECK_PHONE : hasUnknown ? "Agents marked Only on this phone aren't listed on the Agents page." : undefined}>
        <div class="table-box">
          <table class="table">
            <caption class="unseen">Agents that can use {toPhoneName(phone)}</caption>
            <thead><tr><th scope="col">Agent</th><th class="wide" scope="col">Status</th>{isRead && <th class="wide" scope="col">Mode</th>}<th class="wide" scope="col">Last used</th>{isRead && <><th class="wider" scope="col">Last refused</th><th class="wider num" scope="col">Calls today</th></>}<th scope="col"><span class="unseen">Actions</span></th></tr></thead>
            <tbody>{rows.map((row) => <PhoneAgentRowView key={row.key} row={row} phone={phone} isRead={isRead} onAsk={ask} />)}</tbody>
          </table>
        </div>
      </Panel>
    </div>
  );
}
