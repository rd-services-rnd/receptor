import type { Agent, AgentSignIn } from "../../../src/api/owner-api.ts";
import { useOwner } from "../app/owner-context.ts";
import { buildSignOutQuestion } from "../commands/sign-out-question.tsx";
import { Button } from "../controls/button.tsx";
import { Time, TimeForm } from "../controls/time.tsx";
import { toDateClockPhrase } from "../time/time-text.ts";
import { sortByLastUse } from "./agent-listing.ts";
import { findPhoneNameById } from "./agent-names.ts";

const DATE_NOT_RECORDED = "Sign-in date not recorded";

function SignInItem({ agent, signIn }: { agent: Agent; signIn: AgentSignIn }) {
  const { overview, askFirst, nowMs, style } = useOwner();
  const { signedInAtMs, lastUsedAtMs, phoneIds } = signIn;
  const phones = phoneIds.map((phoneId) => findPhoneNameById(overview, phoneId)).join(", ");
  const spoken = signedInAtMs === null ? DATE_NOT_RECORDED.toLowerCase() : `signed in ${toDateClockPhrase(signedInAtMs, nowMs, style)}`;
  return (
    <li class="sign-in-item">
      <div>
        <span class="name">{signedInAtMs === null ? DATE_NOT_RECORDED : <>Signed in <Time atMs={signedInAtMs} form={TimeForm.MomentInSentence} /></>}</span>
        <span class="sub">{lastUsedAtMs === null ? (signedInAtMs === null ? "Last use not recorded" : "Never used") : <>Used <Time atMs={lastUsedAtMs} form={TimeForm.InSentence} /></>} · {phones}</span>
      </div>
      <Button label={`Sign out, ${spoken}`} onPress={() => askFirst(buildSignOutQuestion(agent, signIn, overview, { nowMs, style }))}>Sign out</Button>
    </li>
  );
}

export function AgentSignIns({ agent }: { agent: Agent }) {
  return <ul class="sign-in-items">{sortByLastUse(agent.signIns).map((signIn) => <SignInItem key={signIn.id} agent={agent} signIn={signIn} />)}</ul>;
}
