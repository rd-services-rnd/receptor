import type { Agent } from "../../../src/api/owner-api.ts";
import { Time, TimeForm } from "../controls/time.tsx";

export function LastUsed({ agent }: { agent: Agent }) {
  if (agent.lastUsedAtMs !== null) return <Time atMs={agent.lastUsedAtMs} />;
  return <span class="none">Never</span>;
}

export function LastUsedLine({ agent }: { agent: Agent }) {
  if (agent.lastUsedAtMs !== null) return <>Used <Time atMs={agent.lastUsedAtMs} form={TimeForm.InSentence} /></>;
  return <>Never used</>;
}

export function SignedInAt({ agent, form = TimeForm.Day }: { agent: Agent; form?: TimeForm }) {
  if (agent.signedInAtMs !== null) return <Time atMs={agent.signedInAtMs} form={form} />;
  return <span class="none">Not finished</span>;
}

export function SignedInLine({ agent }: { agent: Agent }) {
  if (agent.signedInAtMs !== null) return <>Signed in <Time atMs={agent.signedInAtMs} form={TimeForm.Day} /></>;
  return <>Sign-in not finished</>;
}
