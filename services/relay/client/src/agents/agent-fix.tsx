import type { ComponentChildren } from "preact";
import { type Agent, AgentState } from "../../../src/api/owner-api.ts";
import { useOwner } from "../app/owner-context.ts";
import { toListText } from "../controls/plain-list.ts";
import { Tone } from "../controls/tone.ts";
import { toAppPlace } from "./agent-names.ts";
import { isWaitingForPhone, listSignedOutPhoneNames, toEndingText } from "./agent-state.ts";

function FixBox({ tone, title, children }: { tone: Tone; title: string; children: ComponentChildren }) {
  return <div class="pane-sec"><div class={`fix ${tone}`}><h3>{title}</h3>{children}</div></div>;
}

function SignInSteps({ agent }: { agent: Agent }) {
  return (
    <ol>
      <li>Open {toAppPlace(agent)} and find Receptor in its connectors.</li>
      <li>Reconnect it, or remove it and add it again with your Receptor address.</li>
      <li>Approve the sign-in on your phone.</li>
    </ol>
  );
}

export function AgentFix({ agent }: { agent: Agent }) {
  const { overview } = useOwner();
  if (isWaitingForPhone(agent)) return <FixBox tone={Tone.Attention} title="Waiting for a phone"><p>Its only phone was replaced. Add a phone before the wait ends, or it disconnects.</p></FixBox>;
  const signedOutOn = listSignedOutPhoneNames(agent, overview);
  switch (agent.state) {
    case AgentState.Ending: return <FixBox tone={Tone.Attention} title="Disconnecting"><p>{toEndingText(agent, overview)}</p></FixBox>;
    case AgentState.SignedOut: return <FixBox tone={Tone.Problem} title="To use it again"><SignInSteps agent={agent} /><p class="note">If you don't use it any more, remove it.</p></FixBox>;
    case AgentState.SigningIn: return <FixBox tone={Tone.Attention} title="Sign-in not finished"><p>Finish signing in to Receptor from {toAppPlace(agent)}, or remove it here.</p></FixBox>;
    case AgentState.SignedIn: return signedOutOn.length === 0 ? null : <FixBox tone={Tone.Attention} title={`To use ${toListText(signedOutOn, "and")} again`}><SignInSteps agent={agent} /></FixBox>;
  }
}
