import { type AgentOutcome, AGENTS_AT_ONCE_MAX, ApiPath, type DisconnectAgentsReply } from "../../../src/api/owner-api.ts";
import { type Answer, sendCommand } from "../api/owner-client.ts";

export async function disconnectAgents(agentIds: readonly string[]): Promise<Answer<DisconnectAgentsReply>> {
  const agents: AgentOutcome[] = [];
  for (let start = 0; start < agentIds.length; start += AGENTS_AT_ONCE_MAX) {
    const sent = agentIds.slice(start, start + AGENTS_AT_ONCE_MAX);
    const answer = await sendCommand(ApiPath.DisconnectAgents, { agentIds: sent });
    if (answer.kind !== "answered" && agents.length === 0) return answer;
    agents.push(...(answer.kind === "answered" ? answer.value.agents : sent.map((agentId) => ({ agentId, isFound: true, isCutOff: false, phones: [] }))));
  }
  return { kind: "answered", value: { agents } };
}
