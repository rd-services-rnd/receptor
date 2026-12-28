import { type Agent, AgentState, type Phone, type PhoneConnection, toAgentPath } from "../../../src/api/owner-api.ts";
import { toPhoneExit } from "../agents/agent-exit.ts";
import { findReasonText, findConnectionNote, isSignedOutOnPhone, toConnectionStateText, toModeText } from "../agents/connection-state.ts";
import { toAgentName } from "../agents/agent-names.ts";
import { toAgentStateText } from "../agents/agent-state.ts";
import { AgentIdentity } from "../agents/agent-table.tsx";
import { LastUsed } from "../agents/agent-times.tsx";
import { PageLink } from "../app/navigation.tsx";
import { type Question, useOwner } from "../app/owner-context.ts";
import { buildDisconnectConnectionQuestion, buildPauseAgentQuestion, buildRemovePhoneQuestion } from "../commands/owner-questions.tsx";
import { Button, ButtonLook } from "../controls/button.tsx";
import { toCountText } from "../controls/plain-list.ts";
import { StateMark } from "../controls/state-mark.tsx";
import { Time } from "../controls/time.tsx";
import type { StateText } from "../controls/tone.ts";
import { toVisible } from "../controls/visible-text.ts";
import type { PhoneAgentRow } from "./phone-agent-rows.ts";

interface RowProps {
  row: PhoneAgentRow;
  phone: Phone;
  isRead: boolean;
  onAsk: (question: Question) => void;
}

const BLANK = <span class="none">—</span>;

function ConnectionLastUsed({ connection: { lastGoodCallMs, signIn } }: { connection: PhoneConnection }) {
  if (lastGoodCallMs === null && signIn.state === "unknown") return BLANK;
  return lastGoodCallMs === null ? <span class="none">Never</span> : <Time atMs={lastGoodCallMs} />;
}

function LastRefused({ connection }: { connection: PhoneConnection | null }) {
  if (connection === null) return BLANK;
  const { lastRefusal } = connection;
  if (lastRefusal === null) return <span class="none">None</span>;
  return <><Time atMs={lastRefusal.atMs} /><span class="sub">{findReasonText(lastRefusal.reason) ?? "Refused"}</span></>;
}

function isEnding(agent: Agent | null): boolean {
  return agent?.state === AgentState.Ending;
}

function canPause({ agent, connection }: PhoneAgentRow, phone: Phone): boolean {
  return phone.isConnected && !isEnding(agent) && connection !== null && !connection.isPaused && !isSignedOutOnPhone(connection);
}

export function PhoneAgentRowView({ row, phone, isRead, onAsk }: RowProps) {
  const { overview, nowMs } = useOwner();
  const { agent, connection, name } = row;
  const place = agent?.phones.find(({ phoneId }) => phoneId === phone.id) ?? null;
  const state: StateText | null = connection !== null && !isEnding(agent) ? toConnectionStateText(connection) : agent === null ? null : toAgentStateText(agent, overview, nowMs);
  const note = connection === null || isEnding(agent) ? null : findConnectionNote(connection);
  const used = connection !== null ? <ConnectionLastUsed connection={connection} /> : agent === null ? BLANK : <LastUsed agent={agent} />;
  const exit = toPhoneExit(agent, connection, phone.id);
  const endAgent = () => {
    if (agent !== null && place !== null) return onAsk(buildRemovePhoneQuestion(agent, place, overview, exit));
    if (connection !== null) onAsk(buildDisconnectConnectionQuestion(name, phone, connection, exit));
  };
  return (
    <tr>
      <td class="main-cell">
        {agent === null ? <span class="name">{name}</span> : <PageLink to={toAgentPath(agent.id)}>{toAgentName(agent)}</PageLink>}
        {agent === null ? <span class="sub">{connection?.client !== null && connection !== null && `${toVisible(connection.client)} · `}Only on this phone</span> : <AgentIdentity agent={agent} />}
        {state !== null && <span class="fold"><StateMark {...state} /></span>}{note !== null && <span class="sub fold">{note}</span>}
      </td>
      <td class="wide">{state !== null && <StateMark {...state} />}{note !== null && <span class="sub">{note}</span>}</td>
      {isRead && <td class="wide nowrap">{connection === null ? BLANK : toModeText(connection.mode) ?? BLANK}</td>}
      <td class="wide when">{used}</td>
      {isRead && <><td class="wider"><LastRefused connection={connection} /></td>
      <td class="wider num">{typeof connection?.callsToday === "number" ? toCountText(connection.callsToday) : BLANK}</td></>}
      <td class="acts-cell">
        <div class="row-acts">
          {connection !== null && canPause(row, phone) && <Button label={`Pause ${name}`} onPress={() => onAsk(buildPauseAgentQuestion(name, phone, connection.ref))}>Pause</Button>}
          {!isEnding(agent) && (place !== null || connection !== null) && <Button look={ButtonLook.Danger} label={`${exit} ${name}`} onPress={endAgent}>{exit}</Button>}
        </div>
      </td>
    </tr>
  );
}
