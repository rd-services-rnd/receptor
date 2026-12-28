import { useState } from "preact/hooks";
import { ApiPath, PagePath, type Phone } from "../../../src/api/owner-api.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { sendCommand } from "../api/owner-client.ts";
import { goTo } from "../app/navigation.tsx";
import { type Question, useOwner } from "../app/owner-context.ts";
import { toFailedNotice } from "../commands/failed-answer.ts";
import { Button, ButtonLook } from "../controls/button.tsx";
import { FormDialog } from "../controls/form-dialog.tsx";
import { TextField } from "../controls/text-field.tsx";
import { Tone } from "../controls/tone.ts";

const PHONE_NAME_MAX_CHARS = 64;
const UNUSABLE_NAME_TEXT = `Use 1 to ${PHONE_NAME_MAX_CHARS} characters.`;

function buildRemoveQuestion(phone: Phone): Question {
  const name = toPhoneName(phone);
  return {
    title: `Remove ${name}?`, confirmLabel: "Remove phone", busyLabel: "Removing…", isDestructive: true,
    body: <><p>Agents will lose access to {name} through your Receptor address.</p><p>Receptor stays on the phone. To add it back, link it again with a new code.</p></>,
    onConfirm: async () => {
      const answer = await sendCommand(ApiPath.UnlinkPhone, { phoneId: phone.id });
      if (answer.kind !== "answered") return toFailedNotice(answer);
      goTo(PagePath.Phones);
      return { tone: Tone.Good, title: `Removed ${name} from your account.`, lines: [] };
    },
  };
}

export function EditPhoneDialog({ phone, onClose }: { phone: Phone; onClose: () => void }) {
  const { refresh, say, askFirst } = useOwner();
  const [name, setName] = useState(phone.name);
  const [isOffered, setIsOffered] = useState(phone.isOfferedToAgents);
  const [error, setError] = useState<string | null>(null);
  const save = async () => {
    const answer = await sendCommand(ApiPath.UpdatePhone, { phoneId: phone.id, name: name.trim(), isOfferedToAgents: isOffered });
    if (answer.kind !== "answered") {
      const { title, lines } = toFailedNotice(answer);
      setError([title, ...lines].join(" "));
      return false;
    }
    if (answer.value.kind === "refused") {
      setError(UNUSABLE_NAME_TEXT);
      return false;
    }
    await refresh();
    say({ tone: Tone.Good, title: `Saved ${name.trim()}.`, lines: [] });
    return true;
  };
  const remove = () => {
    onClose();
    askFirst(buildRemoveQuestion(phone));
  };
  return (
    <FormDialog title="Edit phone" extraAction={<span class="acts-start"><Button look={ButtonLook.Danger} onPress={remove}>Remove phone…</Button></span>} onSave={save} onClose={onClose}>
      <TextField label="Name" value={name} error={error} hint="Shown here and to agents that ask which phones they can use." maxLength={PHONE_NAME_MAX_CHARS} isFirstFocus onChange={setName} />
      <label class="check"><input type="checkbox" checked={isOffered} onChange={(event) => setIsOffered(event.currentTarget.checked)} /><span>Offer this phone when I connect an agent<span class="note">Agents that already use it aren't affected.</span></span></label>
    </FormDialog>
  );
}
