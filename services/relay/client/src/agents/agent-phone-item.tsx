import { useState } from "preact/hooks";
import { type Agent, type AgentPhone, AgentState, type PhoneConnection, toPhonePath } from "../../../src/api/owner-api.ts";
import { PageLink } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { usePhoneRead } from "../api/phone-read.ts";
import { buildPauseAgentQuestion, buildRemovePhoneQuestion } from "../commands/owner-questions.tsx";
import { Button } from "../controls/button.tsx";
import { StateDot } from "../controls/state-mark.tsx";
import { toVisible } from "../controls/visible-text.ts";
import { toPhoneConnectionsPath } from "../phones/phone-paths.ts";
import { withReadAfter } from "../phones/read-after.ts";
import { toPhoneStateText } from "../phones/phone-state.ts";
import { findPhoneNameById, toDistinctAgentName, toPhoneName } from "./agent-names.ts";
import { findConnectionNote, isSignedOutOnPhone, toConnectionStateText, toModeText } from "./connection-state.ts";
import { RenameAgentPhoneDialog } from "./rename-agent-phone.tsx";

function findConnection(connections: readonly PhoneConnection[], agentId: string): PhoneConnection | null {
  return connections.find((connection) => connection.agentId === agentId) ?? null;
}

function ConnectionLine({ connection }: { connection: PhoneConnection }) {
  const { word } = toConnectionStateText(connection);
  return <>{[word, toModeText(connection.mode), findConnectionNote(connection)].filter((part) => part !== null).join(" · ")}</>;
}

export function AgentPhoneItem({ agent, place }: { agent: Agent; place: AgentPhone }) {
  const { overview, askFirst } = useOwner();
  const [isRenaming, setIsRenaming] = useState(false);
  const phone = overview.phones.find(({ id }) => id === place.phoneId) ?? null;
  const isAsked = phone !== null && phone.isConnected && !place.isSignedOut && agent.state === AgentState.SignedIn;
  const reader = usePhoneRead<{ connections: PhoneConnection[] }>(toPhoneConnectionsPath(place.phoneId), isAsked);
  const connection = findConnection(reader.value?.connections ?? [], agent.id);
  const isPausable = isAsked && connection !== null && !connection.isPaused && !isSignedOutOnPhone(connection);
  const pause = () => {
    if (phone === null || connection === null) return;
    askFirst(withReadAfter(buildPauseAgentQuestion(toDistinctAgentName(agent, overview.agents), phone, connection.ref), reader));
  };
  return (
    <li class="phone-item">
      <div class="phone-item-text">
        <span class="name">{phone === null ? findPhoneNameById(overview, place.phoneId) : <><StateDot tone={toPhoneStateText(phone).tone} /><PageLink to={toPhonePath(phone.id)}>{toPhoneName(phone)}</PageLink></>}</span>
        <span class="sub">{phone !== null && toPhoneStateText(phone).word}{connection !== null && <> · <ConnectionLine connection={connection} /></>}{connection === null && place.isSignedOut && " · Signed out"}</span>
        <span class="sub">The agent calls it <span class="mono">{toVisible(place.device)}</span></span>
      </div>
      {agent.state !== AgentState.Ending && (
        <div class="phone-item-acts">
          <Button label={`Rename ${toVisible(place.device)}`} onPress={() => setIsRenaming(true)}>Rename</Button>
          {isPausable && <Button label={`Pause on ${findPhoneNameById(overview, place.phoneId)}`} onPress={pause}>Pause</Button>}
          {agent.phones.length > 1 && <Button label={`Remove ${findPhoneNameById(overview, place.phoneId)}`} onPress={() => askFirst(buildRemovePhoneQuestion(agent, place, overview))}>Remove</Button>}
        </div>
      )}
      {isRenaming && <RenameAgentPhoneDialog agent={agent} place={place} onClose={() => setIsRenaming(false)} />}
    </li>
  );
}
