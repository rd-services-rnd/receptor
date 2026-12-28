import { useOwner } from "../app/owner-context.ts";
import { CopyField } from "../controls/copy-field.tsx";
import { Panel } from "../controls/panel.tsx";
import { toVisible } from "../controls/visible-text.ts";

export function ConnectAgent() {
  const { overview } = useOwner();
  if (!overview.hasAgents) return null;
  return (
    <Panel title="Connect an agent">
      <ol class="steps">
        <li>Open the connector settings in your AI app. In Claude, open claude.ai/customize/connectors, then choose Add, then Add custom connector.</li>
        <li><span>Paste your Receptor address.</span><CopyField text={toVisible(overview.receptorAddress)} label="Receptor address" /></li>
        <li>Sign in, choose which phones it can use, then approve it on each phone.</li>
      </ol>
    </Panel>
  );
}
