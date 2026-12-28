import { type Agent, type AgentSignIn, ApiPath, type Overview } from "../../../src/api/owner-api.ts";
import { findPhoneNameById, toDistinctAgentName } from "../agents/agent-names.ts";
import { sendCommand } from "../api/owner-client.ts";
import type { Question } from "../app/owner-context.ts";
import { toListText } from "../controls/plain-list.ts";
import { type TimeStyle, toDateClockPhrase } from "../time/time-text.ts";
import { toSignedOutNotice } from "./cut-off-result.ts";
import { toFailedNotice } from "./failed-answer.ts";

export function buildSignOutQuestion(agent: Agent, signIn: AgentSignIn, overview: Overview, { nowMs, style }: { nowMs: number; style: TimeStyle }): Question {
  const name = toDistinctAgentName(agent, overview.agents);
  const toName = (phoneId: string) => findPhoneNameById(overview, phoneId);
  const others = agent.signIns.filter(({ id }) => id !== signIn.id);
  const leaving = signIn.phoneIds.filter((phoneId) => !others.some(({ phoneIds }) => phoneIds.includes(phoneId))).map(toName);
  const when = signIn.signedInAtMs === null ? "" : ` from ${toDateClockPhrase(signIn.signedInAtMs, nowMs, style)}`;
  return {
    title: `Sign out this ${name} sign-in?`, confirmLabel: "Sign out", busyLabel: "Signing out…", isDestructive: true,
    body: (
      <>
        <p>The sign-in{when} won't be able to use {toListText(signIn.phoneIds.map(toName), "or")}. {name}'s other {others.length === 1 ? "sign-in keeps" : "sign-ins keep"} working.</p>
        {leaving.length > 0 && <p>No other sign-in uses {toListText(leaving, "or")}, so {name} will be removed from {leaving.length === 1 ? "it" : "them"}. Its triggers and file links there will be deleted.</p>}
        <p>To use it again, sign in again in the agent's app.</p>
      </>
    ),
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.SignOutAgentSignIn, { agentId: agent.id, signInId: signIn.id });
      return answer.kind === "answered" ? toSignedOutNotice(answer.value, name, toName) : toFailedNotice(answer);
    },
  };
}
