import { useEffect, useRef } from "preact/hooks";
import { type Overview, PagePath, type Phone, toPhonePath } from "../../../src/api/owner-api.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { Button, ButtonLook } from "../controls/button.tsx";
import { Icon, IconName } from "../controls/icon.tsx";
import { StateDot } from "../controls/state-mark.tsx";
import { Time, TimeForm } from "../controls/time.tsx";
import { toVisible } from "../controls/visible-text.ts";
import { toPhoneStateText } from "../phones/phone-state.ts";
import { PageLink } from "./navigation.tsx";
import type { PageRoute } from "./page-route.ts";
import { SignOutButton } from "./sign-out-button.tsx";
import { useOwner } from "./owner-context.ts";

function PhoneLink({ phone, isCurrent, onGo }: { phone: Phone; isCurrent: boolean; onGo: () => void }) {
  const { tone, word } = toPhoneStateText(phone);
  return (
    <li>
      <PageLink to={toPhonePath(phone.id)} class="phone-link" isCurrent={isCurrent} onGo={onGo}>
        <StateDot tone={tone} />
        <span class="phone-link-text">
          <span class="name">{toPhoneName(phone)}</span>
          <span class="sub">{word}{!phone.isConnected && phone.lastSeenAtMs !== null && <> · <Time atMs={phone.lastSeenAtMs} form={TimeForm.InSentence} /></>}</span>
        </span>
      </PageLink>
    </li>
  );
}

function AccountFoot({ accountLabel }: Pick<Overview, "accountLabel">) {
  return (
    <div class="account">
      {accountLabel !== null && <span class="email" title={toVisible(accountLabel)}>{toVisible(accountLabel)}</span>}
      <SignOutButton look={ButtonLook.Quiet}>Sign out</SignOutButton>
    </div>
  );
}

function SidebarLinks({ route, onGo }: { route: PageRoute; onGo: () => void }) {
  const { overview } = useOwner();
  return (
    <>
      <ul class="nav">
        <li><PageLink to={PagePath.Phones} class="nav-link" isCurrent={route.kind === "phones"} onGo={onGo}><Icon name={IconName.Overview} />All phones</PageLink></li>
        {overview.hasAgents && <li><PageLink to={PagePath.Agents} class="nav-link" isCurrent={route.kind === "agents"} onGo={onGo}><Icon name={IconName.Agent} />Agents<span class="count">{overview.agents.length}</span></PageLink></li>}
      </ul>
      <h2 class="nav-label" id="nav-phones">Phones</h2>
      <ul class="nav" aria-labelledby="nav-phones">
        {overview.phones.map((phone) => <PhoneLink key={phone.id} phone={phone} isCurrent={route.kind === "phone" && route.phoneId === phone.id} onGo={onGo} />)}
        <li><PageLink to={PagePath.LinkPhone} class="nav-link" isCurrent={route.kind === "link-phone"} onGo={onGo}><Icon name={IconName.Plus} />Link a phone</PageLink></li>
      </ul>
      <h2 class="nav-label" id="nav-account">Account</h2>
      <ul class="nav" aria-labelledby="nav-account">
        <li><PageLink to={PagePath.Plan} class="nav-link" isCurrent={route.kind === "plan"} onGo={onGo}><Icon name={IconName.Usage} />{overview.hasPlans ? "Usage and plan" : "Usage"}</PageLink></li>
        <li><PageLink to={PagePath.Settings} class="nav-link" isCurrent={route.kind === "settings"} onGo={onGo}><Icon name={IconName.Settings} />Settings</PageLink></li>
      </ul>
      <AccountFoot accountLabel={overview.accountLabel} />
    </>
  );
}

export function Brand() {
  return (
    <span class="brand">
      <svg viewBox="24 24 60 60" aria-hidden="true"><path class="mark-ring" d="M73.13 48.15A20 20 0 1 1 59.85 34.87" /><circle class="mark-dot" cx="68.14" cy="39.86" r="7" /></svg>
      Receptor
    </span>
  );
}

export function Sidebar({ route }: { route: PageRoute }) {
  return <nav class="sidebar" aria-label="Dashboard"><Brand /><SidebarLinks route={route} onGo={() => {}} /></nav>;
}

export function Drawer({ route, onClose }: { route: PageRoute; onClose: () => void }) {
  const drawer = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    drawer.current?.showModal();
    return () => drawer.current?.close();
  }, []);
  const onClick = (event: MouseEvent) => {
    if (event.target === drawer.current) onClose();
  };
  return (
    <dialog ref={drawer} class="drawer" aria-label="Menu" onClose={onClose} onClick={onClick}>
      <nav class="sidebar" aria-label="Dashboard">
        <div class="drawer-head"><Brand /><Button look={ButtonLook.Quiet} icon={IconName.Close} label="Close menu" onPress={onClose} /></div>
        <SidebarLinks route={route} onGo={onClose} />
      </nav>
    </dialog>
  );
}
