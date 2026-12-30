import { type Agent, AgentState, ApiPath } from "../../../src/api/owner-api.ts";
import { useOwner } from "../app/owner-context.ts";
import { buildDisconnectAgentQuestion } from "../commands/owner-questions.tsx";
import { Button, ButtonLook } from "../controls/button.tsx";
import { IconName } from "../controls/icon.tsx";
import { Pane, PaneSection } from "../controls/pane.tsx";
import { toCountText } from "../controls/plain-list.ts";
import { StateMark } from "../controls/state-mark.tsx";
import { Time, TimeForm } from "../controls/time.tsx";
import { toFutureText } from "../time/time-text.ts";
import { AgentExit, toAgentExit } from "./agent-exit.ts";
import { AgentFix } from "./agent-fix.tsx";
import { canAddPhone, canDisconnect } from "./agent-listing.ts";
import { toAgentName } from "./agent-names.ts";
import { AgentPhoneItem } from "./agent-phone-item.tsx";
import { AgentSignIns } from "./agent-sign-ins.tsx";
import { isWaitingForPhone, toAgentStateText } from "./agent-state.ts";
import { AgentIdentity } from "./agent-table.tsx";
import { LastUsed, SignedInAt } from "./agent-times.tsx";

function SignInFacts({ agent, isShared }: { agent: Agent; isShared: boolean }) {
  const { overview, nowMs } = useOwner();
  return (
    <dl class="facts">
      <dt>Status</dt><dd><StateMark {...toAgentStateText(agent, overview, nowMs)} /></dd>
      {!isShared && <><dt>Signed in</dt><dd><SignedInAt agent={agent} form={TimeForm.Moment} /></dd></>}
      {!isShared && agent.state === AgentState.SignedIn && agent.signInEndsAtMs !== null && <><dt>{isWaitingForPhone(agent) ? "Wait ends" : "Sign-in ends"}</dt><dd><Time atMs={agent.signInEndsAtMs} form={TimeForm.Moment} /><span class="sub">{toFutureText(agent.signInEndsAtMs, nowMs)}{!isWaitingForPhone(agent) && ", unless it's used before then"}</span></dd></>}
      <dt>Last used</dt><dd><LastUsed agent={agent} /></dd>
      <dt>Calls today</dt><dd>{toCountText(agent.callsToday)}</dd>
    </dl>
  );
}

function AddPhone({ agent }: { agent: Agent }) {
  const { overview } = useOwner();
  if (!overview.phones.some(({ id }) => canAddPhone(agent, id))) return null;
  return (
    <form method="post" action={ApiPath.AddAgentPhone} class="add-phone">
      <input type="hidden" name="agent" value={agent.id} />
      <Button type="submit" icon={IconName.Plus}>Add a phone</Button>
      <span class="note">You approve it on the phone.</span>
    </form>
  );
}

function toExitNote(agent: Agent): string {
  if (toAgentExit(agent) === AgentExit.Disconnect) return "Stops it using every phone. Its triggers and file links are deleted.";
  return agent.phones.length === 0 ? "Removes it from your account." : "Removes it from your account and your phones.";
}

export function AgentPane({ agent, onClose }: { agent: Agent; onClose: () => void }) {
  const { overview, askFirst } = useOwner();
  const exit = toAgentExit(agent);
  const isShared = agent.signIns.length > 1;
  return (
    <Pane title={toAgentName(agent)} about={<AgentIdentity agent={agent} />} backText="All agents" onClose={onClose}>
      <AgentFix agent={agent} />
      <PaneSection title={isShared ? "Summary" : "Sign-in"}><SignInFacts agent={agent} isShared={isShared} /></PaneSection>
      <PaneSection title="Phones">
        {agent.phones.length === 0 ? <p class="note">{agent.state === AgentState.SigningIn ? "No phone has approved it yet." : "It can't use any phone."}</p> : <ul class="phone-items">{agent.phones.map((phone) => <AgentPhoneItem key={phone.phoneId} agent={agent} place={phone} />)}</ul>}
        <AddPhone agent={agent} />
      </PaneSection>
      {isShared && <PaneSection title="Sign-ins"><AgentSignIns agent={agent} /></PaneSection>}
      {canDisconnect(agent) && (
        <PaneSection title={exit}>
          <p class="note">{toExitNote(agent)}</p>
          <Button look={ButtonLook.Danger} icon={IconName.Power} onPress={() => askFirst(buildDisconnectAgentQuestion(agent, overview))}>{exit}</Button>
        </PaneSection>
      )}
    </Pane>
  );
}
