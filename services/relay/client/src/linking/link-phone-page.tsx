import { useState } from "preact/hooks";
import { ApiPath, LinkRefusal, toPhonePath } from "../../../src/api/owner-api.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { sendCommand } from "../api/owner-client.ts";
import { goTo } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { Page } from "../app/page.tsx";
import { toFailedNotice } from "../commands/failed-answer.ts";
import { Button, ButtonLook } from "../controls/button.tsx";
import { Panel } from "../controls/panel.tsx";
import { TextField } from "../controls/text-field.tsx";
import { Tone } from "../controls/tone.ts";
import { LINK_CODE_ACTION, LinkSteps } from "../phones/link-steps.tsx";
import { isWholeLinkCode, LINK_CODE_SHAPE, SHORT_CODE_TEXT, toLinkRefusalText, toTidyLinkCode } from "./link-code-text.ts";

const ADD = "";

function ReplaceChoice({ replacedId, onChoose }: { replacedId: string; onChoose: (phoneId: string) => void }) {
  const { overview: { phones, phonesMax } } = useOwner();
  const isFull = phones.length >= phonesMax;
  return (
    <fieldset class="choices">
      <legend>What should this phone do?</legend>
      <label class="check"><input type="radio" name="replace" checked={replacedId === ADD} disabled={isFull} onChange={() => onChoose(ADD)} /><span>Join my other phones{isFull && <span class="note">Your account has {phonesMax} phones, the most it can have.</span>}</span></label>
      {phones.map((phone) => (
        <label key={phone.id} class="check"><input type="radio" name="replace" checked={replacedId === phone.id} onChange={() => onChoose(phone.id)} /><span>Replace {toPhoneName(phone)}</span></label>
      ))}
    </fieldset>
  );
}

export function LinkPhonePage() {
  const { overview, refresh, say } = useOwner();
  const { phones, phonesMax } = overview;
  const isFull = phones.length >= phonesMax;
  const [code, setCode] = useState("");
  const [replacedId, setReplacedId] = useState(ADD);
  const [error, setError] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);
  const mustReplace = isFull && replacedId === ADD;

  const link = async () => {
    if (!isWholeLinkCode(code)) return setError(SHORT_CODE_TEXT);
    if (mustReplace) return setError("Choose which phone to replace.");
    setError(null);
    setIsBusy(true);
    const answer = await sendCommand(ApiPath.LinkPhone, { code, replacedPhoneId: replacedId === ADD ? null : replacedId });
    if (answer.kind === "answered" && answer.value.kind === "linked") {
      const { phoneId } = answer.value;
      await refresh();
      goTo(toPhonePath(phoneId));
      return say({ tone: Tone.Good, title: "Phone linked.", lines: ["Agents you allow can reach it through your Receptor address."] });
    }
    setIsBusy(false);
    if (answer.kind !== "answered") {
      const { title, lines } = toFailedNotice(answer);
      return setError([title, ...lines].join(" "));
    }
    if (answer.value.kind === "refused") {
      setError(toLinkRefusalText(answer.value.reason, phonesMax));
      if (answer.value.reason === LinkRefusal.AccountFull) void refresh();
    }
  };
  const onSubmit = (event: Event) => {
    event.preventDefault();
    if (!isBusy) void link();
  };
  return (
    <Page title="Link a phone">
      <div class="content narrow-content">
        <Panel title="New phone"><LinkSteps /></Panel>
        <Panel title={LINK_CODE_ACTION}>
          <ol class="steps">
            <li>On Android, tap See all beside Agents, then your address. Tap Manage this address if shown. On iPhone, open Settings, then Receptor address.</li>
            <li>To link again, tap Get a link code. To change accounts, choose Switch account first. This moves the phone to the new account.</li>
          </ol>
        </Panel>
        <Panel title="Enter the link code">
          <form class="panel-pad link-form" onSubmit={onSubmit} noValidate>
            <TextField label="Link code" value={code} error={error} hint="Shown in Receptor on the phone. It works once, for 10 minutes." placeholder={LINK_CODE_SHAPE} isCode onChange={(typed) => setCode(toTidyLinkCode(typed))} />
            {phones.length > 0 && <ReplaceChoice replacedId={replacedId} onChoose={setReplacedId} />}
            {replacedId !== ADD && <p class="note">Replacing a phone unlinks the old phone. Its agents must connect again.</p>}
            <p><Button type="submit" look={ButtonLook.Ink} isBusy={isBusy}>{isBusy ? "Linking…" : "Link phone"}</Button></p>
          </form>
        </Panel>
      </div>
    </Page>
  );
}
