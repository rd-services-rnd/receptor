import { useState } from "preact/hooks";
import { type Agent, type AgentPhone, ApiPath } from "../../../src/api/owner-api.ts";
import { sendCommand } from "../api/owner-client.ts";
import { useOwner } from "../app/owner-context.ts";
import { toFailedNotice } from "../commands/failed-answer.ts";
import { FormDialog } from "../controls/form-dialog.tsx";
import { TextField } from "../controls/text-field.tsx";
import { Tone } from "../controls/tone.ts";
import { findPhoneNameById, toDistinctAgentName } from "./agent-names.ts";

const REFUSAL_TEXT = {
  taken: "Another of this agent's phones has this name. Choose a different one.",
  unusable: "Use lower-case letters, numbers and dashes.",
};

export function RenameAgentPhoneDialog({ agent, place, onClose }: { agent: Agent; place: AgentPhone; onClose: () => void }) {
  const { overview, refresh, say } = useOwner();
  const [device, setDevice] = useState(place.device);
  const [error, setError] = useState<string | null>(null);
  const agentName = toDistinctAgentName(agent, overview.agents);
  const phone = findPhoneNameById(overview, place.phoneId);
  const save = async () => {
    const answer = await sendCommand(ApiPath.RenameAgentPhone, { agentId: agent.id, phoneId: place.phoneId, device: device.trim() });
    if (answer.kind !== "answered") {
      const { title, lines } = toFailedNotice(answer);
      setError([title, ...lines].join(" "));
      return false;
    }
    if (answer.value.kind === "refused") {
      setError(REFUSAL_TEXT[answer.value.reason]);
      return false;
    }
    await refresh();
    say({ tone: Tone.Good, title: `${agentName} now calls ${phone} ${device.trim()}.`, lines: [] });
    return true;
  };
  return (
    <FormDialog title={`Rename ${phone} for ${agentName}`} onSave={save} onClose={onClose}>
      <TextField label="Name the agent uses" value={device} error={error} hint={REFUSAL_TEXT.unusable} isFirstFocus onChange={setDevice} />
    </FormDialog>
  );
}
