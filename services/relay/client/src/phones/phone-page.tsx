import { useState } from "preact/hooks";
import { PagePath, type Phone, type PhoneConnection, PhoneTab, toPhonePath } from "../../../src/api/owner-api.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { type PhoneReader, usePhoneRead } from "../api/phone-read.ts";
import { MissingPage } from "../app/missing-page.tsx";
import { PageLink } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { Page } from "../app/page.tsx";
import { buildDisconnectPhoneQuestion, buildPausePhoneQuestion } from "../commands/owner-questions.tsx";
import { Button, ButtonLook } from "../controls/button.tsx";
import { IconName } from "../controls/icon.tsx";
import { StateMark } from "../controls/state-mark.tsx";
import { Time, TimeForm } from "../controls/time.tsx";
import { toCountText } from "../controls/plain-list.ts";
import { toVisible } from "../controls/visible-text.ts";
import { ActivityView } from "../activity/activity-view.tsx";
import { HistoryTab } from "../history/history-tab.tsx";
import { EditPhoneDialog } from "./edit-phone.tsx";
import { type PhoneAgentRow, listPhoneAgentRows } from "./phone-agent-rows.ts";
import { hasAgentList, PhoneAgentsTab } from "./phone-agents-tab.tsx";
import { toPhoneConnectionsPath } from "./phone-paths.ts";
import { withReadAfter } from "./read-after.ts";
import { findToDropText, hasConnected, toPhoneStateText, toPlatformText } from "./phone-state.ts";

const TAB_LABELS: Record<PhoneTab, string> = {
  [PhoneTab.Agents]: "Agents",
  [PhoneTab.Activity]: "Activity",
  [PhoneTab.History]: "Connection history",
};

const NO_CONNECTIONS: readonly PhoneConnection[] = [];

interface PhoneAgentsRead {
  reader: PhoneReader<{ connections: PhoneConnection[] }>;
  rows: readonly PhoneAgentRow[];
}

function PhoneSummary({ phone }: { phone: Phone }) {
  const toDrop = findToDropText(phone);
  const device = [toPlatformText(phone), phone.appVersion === null ? null : `Receptor ${toVisible(phone.appVersion)}`].filter((part) => part !== null).join(", ");
  return (
    <div class="phone-summary">
      <StateMark {...toPhoneStateText(phone)} />
      {!phone.isConnected && phone.lastSeenAtMs !== null && <span>Last connected <Time atMs={phone.lastSeenAtMs} form={TimeForm.InSentence} /></span>}
      {device !== "" && <span>{device}</span>}
      {!phone.isOfferedToAgents && <span>Not offered to new agents</span>}
      {toDrop !== null && <span>{toDrop}</span>}
    </div>
  );
}

function TabLinks({ phone, tab, agentCount }: { phone: Phone; tab: PhoneTab; agentCount: number | null }) {
  return (
    <nav class="tabs" aria-label={toPhoneName(phone)}>
      {Object.values(PhoneTab).map((each) => (
        <PageLink key={each} to={toPhonePath(phone.id, each)} class="tab" isCurrent={each === tab}>{TAB_LABELS[each]}{each === PhoneTab.Agents && agentCount !== null && <span class="count">{toCountText(agentCount)}</span>}</PageLink>
      ))}
    </nav>
  );
}

function TabBody({ phone, tab, read: { reader, rows } }: { phone: Phone; tab: PhoneTab; read: PhoneAgentsRead }) {
  switch (tab) {
    case PhoneTab.Agents: return <PhoneAgentsTab phone={phone} reader={reader} rows={rows} />;
    case PhoneTab.Activity: return <ActivityView phone={phone} connections={reader.value?.connections ?? NO_CONNECTIONS} />;
    case PhoneTab.History: return <HistoryTab phone={phone} />;
  }
}

function KnownPhonePage({ phone, tab }: { phone: Phone; tab: PhoneTab }) {
  const { overview, askFirst } = useOwner();
  const [isEditing, setIsEditing] = useState(false);
  const reader = usePhoneRead<{ connections: PhoneConnection[] }>(toPhoneConnectionsPath(phone.id), phone.isConnected);
  const rows = listPhoneAgentRows(overview.agents, phone.id, reader.value?.connections ?? null);
  const actions = (
    <>
      <Button icon={IconName.Edit} onPress={() => setIsEditing(true)}>Edit phone</Button>
      {phone.isConnected && <Button icon={IconName.Pause} onPress={() => askFirst(withReadAfter(buildPausePhoneQuestion(phone), reader))}>Pause Receptor</Button>}
      {(rows.length > 0 || phone.isConnected) && <Button look={ButtonLook.Danger} icon={IconName.Power} onPress={() => askFirst(withReadAfter(buildDisconnectPhoneQuestion(phone, rows.map(({ name }) => name)), reader))}>Disconnect every agent</Button>}
    </>
  );
  return (
    <Page title={toPhoneName(phone)} crumb={<PageLink to={PagePath.Phones}>Phones</PageLink>} actions={actions}>
      <div class="phone-head"><PhoneSummary phone={phone} /><TabLinks phone={phone} tab={tab} agentCount={rows.length > 0 || hasAgentList(phone, reader) ? rows.length : null} /></div>
      {hasConnected(phone) || rows.length > 0
        ? <TabBody phone={phone} tab={tab} read={{ reader, rows }} />
        : <div class="content"><div class="panel empty"><p class="what">Waiting for {toPhoneName(phone)} to connect</p><p>Open Receptor on the phone and check that it has internet access.</p></div></div>}
      {isEditing && <EditPhoneDialog phone={phone} onClose={() => setIsEditing(false)} />}
    </Page>
  );
}

export function PhonePage({ phoneId, tab }: { phoneId: string; tab: PhoneTab }) {
  const { overview } = useOwner();
  const phone = overview.phones.find(({ id }) => id === phoneId);
  if (phone === undefined) return <MissingPage title="Phone not found"><p>No phone with this address is linked to your account. It may have been removed.</p></MissingPage>;
  return <KnownPhonePage phone={phone} tab={tab} />;
}
