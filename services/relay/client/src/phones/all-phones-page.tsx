import { PagePath, type Phone, toPhonePath } from "../../../src/api/owner-api.ts";
import { AgentSummary } from "../agents/agent-summary.tsx";
import { ConnectAgent } from "../agents/connect-agent.tsx";
import { countUsedToday, listPhoneAgents } from "../agents/agent-listing.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { PageLink } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { Page } from "../app/page.tsx";
import { buildPauseEveryQuestion } from "../commands/owner-questions.tsx";
import { Button } from "../controls/button.tsx";
import { IconName } from "../controls/icon.tsx";
import { Panel } from "../controls/panel.tsx";
import { toCountText } from "../controls/plain-list.ts";
import { StateMark } from "../controls/state-mark.tsx";
import { Time, TimeForm } from "../controls/time.tsx";
import { toVisible } from "../controls/visible-text.ts";
import { AccountStats } from "../usage/account-stats.tsx";
import { LimitAlert } from "../usage/limit-alert.tsx";
import { LINK_CODE_ACTION, LinkSteps } from "./link-steps.tsx";
import { countRefusals, findLatestRefusal, findToDropText, toPhoneStateText } from "./phone-state.ts";

function LastConnected({ phone }: { phone: Phone }) {
  if (phone.isConnected) return <>Now</>;
  return phone.lastSeenAtMs === null ? <span class="none">Not yet</span> : <Time atMs={phone.lastSeenAtMs} />;
}

function RefusedCell({ phone }: { phone: Phone }) {
  const latest = findLatestRefusal(phone);
  if (latest === null) return <span class="none">None</span>;
  return <>{toCountText(countRefusals(phone))}<span class="sub">{latest.label}, <Time atMs={latest.latestMs} form={TimeForm.InSentence} /></span></>;
}

function PhoneRow({ phone }: { phone: Phone }) {
  const { overview } = useOwner();
  const agents = listPhoneAgents(overview.agents, phone.id);
  const usedToday = countUsedToday(agents);
  const toDrop = findToDropText(phone);
  const version = phone.appVersion === null ? null : `Receptor ${toVisible(phone.appVersion)}`;
  return (
    <tr class="row">
      <td class="main-cell"><PageLink to={toPhonePath(phone.id)} class="row-link">{toPhoneName(phone)}</PageLink>{version !== null && <span class="sub">{version}</span>}</td>
      <td><StateMark {...toPhoneStateText(phone)} />{toDrop !== null && <span class="sub">{toDrop}</span>}{!phone.isConnected && <span class="sub fold">{phone.lastSeenAtMs === null ? null : <Time atMs={phone.lastSeenAtMs} />}</span>}</td>
      <td class="wide when"><LastConnected phone={phone} /></td>
      {overview.hasAgents && <td class="num-left">{toCountText(agents.length)}<span class="sub wide">{usedToday === 0 ? "None used today" : `${toCountText(usedToday)} used today`}</span></td>}
      <td class="wide"><RefusedCell phone={phone} /></td>
    </tr>
  );
}

function PhonesTable() {
  const { overview } = useOwner();
  const hasDisconnected = overview.phones.some(({ isConnected }) => !isConnected);
  return (
    <Panel title="Phones" about={overview.hasAgents ? "Only agents on this account are counted." : undefined} foot={hasDisconnected ? "Only a connected phone can be paused from here." : undefined}>
      <div class="table-box">
        <table class="table">
          <caption class="unseen">Phones</caption>
          <thead><tr><th scope="col">Phone</th><th scope="col">Status</th><th class="wide" scope="col">Last connected</th>{overview.hasAgents && <th scope="col">Agents</th>}<th class="wide" scope="col">Refused calls</th></tr></thead>
          <tbody>{overview.phones.map((phone) => <PhoneRow key={phone.id} phone={phone} />)}</tbody>
        </table>
      </div>
    </Panel>
  );
}

export function AllPhonesPage() {
  const { overview, askFirst } = useOwner();
  const canPause = overview.phones.some(({ isConnected }) => isConnected);
  const pause = <Button icon={IconName.Pause} onPress={() => askFirst(buildPauseEveryQuestion(overview))}>Pause every phone</Button>;
  if (overview.phones.length === 0) {
    return <Page title="All phones"><div class="content"><Panel title="Link your first phone" foot={<PageLink to={PagePath.LinkPhone} class="btn ink">{LINK_CODE_ACTION}</PageLink>}><LinkSteps isOnPhonesPage /></Panel></div></Page>;
  }
  return (
    <Page title="All phones" actions={canPause ? pause : undefined}>
      <div class="content">
        <LimitAlert />
        <AccountStats />
        <PhonesTable />
        {overview.agents.length === 0 ? <ConnectAgent /> : <AgentSummary />}
      </div>
    </Page>
  );
}
