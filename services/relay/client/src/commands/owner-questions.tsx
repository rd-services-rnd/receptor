import { type Agent, type AgentPhone, ApiError, ApiPath, type Overview, type Phone, type PhoneConnection, type PhoneOutcome, PhoneResult } from "../../../src/api/owner-api.ts";
import { AgentExit, EXIT_BUSY_LABELS, toAgentExit, toManyExit } from "../agents/agent-exit.ts";
import { findPhoneNameById, listAgentPhoneNames, toDistinctAgentName, toPhoneName } from "../agents/agent-names.ts";
import { sendCommand } from "../api/owner-client.ts";
import type { Question } from "../app/owner-context.ts";
import { toCounted, toListText } from "../controls/plain-list.ts";
import { toAgentCutOffNotice, toDirectCutOffNotice, toManyCutOffNotice, toPhoneCutOffNotice } from "./cut-off-result.ts";
import { disconnectAgents } from "./disconnect-agents.ts";
import { DisconnectList } from "./disconnect-list.tsx";
import { toFailedNotice } from "./failed-answer.ts";
import { toPauseEveryNotice, toPauseNotice } from "./pause-result.ts";

const PAUSING = "Pausing…";

export function buildPausePhoneQuestion(phone: Phone): Question {
  const name = toPhoneName(phone);
  return {
    title: `Pause Receptor on ${name}?`, confirmLabel: "Pause Receptor", busyLabel: PAUSING, isDestructive: false,
    body: <p>Agents can't use {name} until you resume Receptor on the phone.</p>,
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.Pause, { phoneId: phone.id, ref: null });
      return answer.kind === "answered" ? toPauseNotice(answer.value.phone.result, name, null) : toFailedNotice(answer);
    },
  };
}

async function pausePhone(phoneId: string): Promise<PhoneOutcome> {
  const answer = await sendCommand(ApiPath.Pause, { phoneId, ref: null });
  return answer.kind === "answered" ? answer.value.phone : { phoneId, result: PhoneResult.NoAnswer };
}

export function buildPauseEveryQuestion({ phones }: Pick<Overview, "phones">): Question {
  const connected = phones.filter(({ isConnected }) => isConnected);
  const offline = phones.filter(({ isConnected }) => !isConnected).map(toPhoneName);
  return {
    title: "Pause every phone?", confirmLabel: `Pause ${toCounted(connected.length, "phone")}`, busyLabel: PAUSING, isDestructive: false,
    body: (
      <>
        <p>Agents can't use {toListText(connected.map(toPhoneName), "or")} until you resume Receptor on {connected.length === 1 ? "the phone" : "each phone"}.</p>
        {offline.length > 0 && <p>{toListText(offline, "and")} {offline.length === 1 ? "is" : "are"} disconnected and can't be paused from here.</p>}
      </>
    ),
    onConfirm: async () => toPauseEveryNotice(await Promise.all(connected.map(({ id }) => pausePhone(id))), (id) => findPhoneNameById({ phones }, id)),
  };
}

export function buildPauseAgentQuestion(agentName: string, phone: Phone, ref: string): Question {
  const name = toPhoneName(phone);
  return {
    title: `Pause ${agentName} on ${name}?`, confirmLabel: "Pause agent", busyLabel: PAUSING, isDestructive: false,
    body: <p>It can't use {name} until you resume it in Receptor on the phone.</p>,
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.Pause, { phoneId: phone.id, ref });
      return answer.kind === "answered" ? toPauseNotice(answer.value.phone.result, name, agentName) : toFailedNotice(answer);
    },
  };
}

function toAgentExitText(exit: AgentExit, phones: readonly string[]): string {
  if (exit === AgentExit.Disconnect) return phones.length === 0 ? "It isn't connected to a phone. Its sign-in will be deleted." : `It won't be able to use ${toListText(phones, "or")}. Its triggers and file links will be deleted.`;
  return `It will be removed from ${toListText(["your account", ...phones], "and")}.${phones.length === 0 ? "" : " Its triggers and file links will be deleted."}`;
}

export function buildDisconnectAgentQuestion(agent: Agent, overview: Overview, exit: AgentExit = toAgentExit(agent)): Question {
  const name = toDistinctAgentName(agent, overview.agents);
  const phones = listAgentPhoneNames(agent, overview);
  return {
    title: `${exit} ${name}?`, confirmLabel: exit, busyLabel: EXIT_BUSY_LABELS[exit], isDestructive: true,
    body: (
      <>
        <p>{toAgentExitText(exit, phones)}</p>
        <p>To use it again, sign in again in the agent's app.</p>
      </>
    ),
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.DisconnectAgents, { agentIds: [agent.id] });
      if (answer.kind !== "answered") return toFailedNotice(answer);
      const outcome = answer.value.agents.find(({ agentId }) => agentId === agent.id);
      if (outcome === undefined) return toFailedNotice({ kind: "unreachable" });
      if (!outcome.isFound) return toFailedNotice({ kind: "refused", error: ApiError.UnknownAgent });
      return toAgentCutOffNotice(outcome, name, phones, (id) => findPhoneNameById(overview, id), exit);
    },
  };
}

export function buildDisconnectManyQuestion(agents: readonly Agent[], overview: Overview, onDone: () => void): Question {
  const toName = (agentId: string) => {
    const agent = overview.agents.find(({ id }) => id === agentId);
    return agent === undefined ? agentId : toDistinctAgentName(agent, overview.agents);
  };
  const exit = toManyExit(agents);
  const action = `${exit} ${toCounted(agents.length, "agent")}`;
  return {
    title: `${action}?`, confirmLabel: action, busyLabel: EXIT_BUSY_LABELS[exit], isDestructive: true,
    body: (
      <>
        <p>{exit === AgentExit.Remove && "They will be removed from your account and your phones. "}Their triggers and file links will be deleted. To use one again, sign in again in its app.</p>
        <DisconnectList agents={agents} exit={exit} />
      </>
    ),
    onConfirm: async () => {
      const answer = await disconnectAgents(agents.map(({ id }) => id));
      if (answer.kind !== "answered") return toFailedNotice(answer);
      onDone();
      return toManyCutOffNotice(answer.value.agents, toName, (id) => findPhoneNameById(overview, id), exit);
    },
  };
}

export function buildRemovePhoneQuestion(agent: Agent, { phoneId }: AgentPhone, overview: Overview, exit?: AgentExit): Question {
  const name = toDistinctAgentName(agent, overview.agents);
  const phone = findPhoneNameById(overview, phoneId);
  const others = agent.phones.filter((other) => other.phoneId !== phoneId).map((other) => findPhoneNameById(overview, other.phoneId));
  if (others.length === 0) return buildDisconnectAgentQuestion(agent, overview, exit);
  return {
    title: `Remove ${phone} from ${name}?`, confirmLabel: "Remove phone", busyLabel: EXIT_BUSY_LABELS[AgentExit.Remove], isDestructive: true,
    body: <p>It won't be able to use {phone}, and its triggers and file links there will be deleted. It can still use {toListText(others, "and")}.</p>,
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.RemoveAgentPhone, { agentId: agent.id, phoneId });
      return answer.kind === "answered" ? toAgentCutOffNotice(answer.value, name, [phone], (id) => findPhoneNameById(overview, id)) : toFailedNotice(answer);
    },
  };
}

export function buildDisconnectConnectionQuestion(agentName: string, phone: Phone, { ref, agentId }: PhoneConnection, exit: AgentExit): Question {
  const name = toPhoneName(phone);
  return {
    title: `${exit} ${agentName} from ${name}?`, confirmLabel: exit, busyLabel: EXIT_BUSY_LABELS[exit], isDestructive: true,
    body: <p>{exit === AgentExit.Disconnect && `It won't be able to use ${name}. `}Its triggers and file links there will be deleted.</p>,
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.DisconnectConnection, { phoneId: phone.id, ref });
      if (answer.kind !== "answered") return toFailedNotice(answer);
      const result = answer.value.phones[0]?.result;
      if (result === undefined) return toFailedNotice({ kind: "unreachable" });
      return agentId === null ? toDirectCutOffNotice(result, agentName, name, exit) : toAgentCutOffNotice(answer.value, agentName, [name], () => name, exit);
    },
  };
}

export function buildDisconnectPhoneQuestion(phone: Phone, agentNames: readonly string[]): Question {
  const name = toPhoneName(phone);
  return {
    title: `Disconnect every agent from ${name}?`, confirmLabel: "Disconnect every agent", busyLabel: EXIT_BUSY_LABELS[AgentExit.Disconnect], isDestructive: true,
    body: (
      <>
        <p>No agent will be able to use {name}. Their triggers and file links there will be deleted.</p>
        {agentNames.length > 0 && <ul class="names">{agentNames.map((agent, at) => <li key={at}>{agent}</li>)}</ul>}
      </>
    ),
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.DisconnectPhone, { phoneId: phone.id });
      if (answer.kind !== "answered") return toFailedNotice(answer);
      const result = answer.value.phones[0]?.result;
      if (result === undefined) return toFailedNotice({ kind: "unreachable" });
      return toPhoneCutOffNotice(result, name);
    },
  };
}
