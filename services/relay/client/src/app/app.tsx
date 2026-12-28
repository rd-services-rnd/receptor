import { useCallback, useEffect, useMemo, useRef, useState } from "preact/hooks";
import { AgentsPage } from "../agents/agents-page.tsx";
import { Button } from "../controls/button.tsx";
import { ConfirmDialog } from "../controls/confirm-dialog.tsx";
import { Skeleton } from "../controls/panel.tsx";
import { LinkPhonePage } from "../linking/link-phone-page.tsx";
import { AllPhonesPage } from "../phones/all-phones-page.tsx";
import { PhonePage } from "../phones/phone-page.tsx";
import { PlanPage } from "../plan/plan-page.tsx";
import { SettingsPage } from "../settings/settings-page.tsx";
import { getViewerTimeZone } from "../time/time-text.ts";
import { useNow } from "./clock.ts";
import { MissingPage } from "./missing-page.tsx";
import { usePathname } from "./navigation.tsx";
import { type OverviewFeed, useOverviewFeed } from "./overview-feed.ts";
import { type Notice, type Owner, OwnerContext, type Question } from "./owner-context.ts";
import { type PageRoute, parsePageRoute } from "./page-route.ts";
import { ShellContext } from "./shell-context.ts";
import { Brand, Drawer, Sidebar } from "./sidebar.tsx";
import { NoticeStrip, OutOfDateStrip } from "./strip.tsx";

const STYLE = { timeZone: getViewerTimeZone() };

function PageBody({ route }: { route: PageRoute }) {
  switch (route.kind) {
    case "phones": return <AllPhonesPage />;
    case "agents": return <AgentsPage agentId={route.agentId} />;
    case "phone": return <PhonePage key={route.phoneId} phoneId={route.phoneId} tab={route.tab} />;
    case "link-phone": return <LinkPhonePage />;
    case "plan": return <PlanPage />;
    case "settings": return <SettingsPage />;
    case "missing": return <MissingPage />;
  }
}

function toPageKey(route: PageRoute): string {
  return route.kind === "phone" ? route.phoneId : route.kind;
}

function usePageFocus(route: PageRoute): void {
  const pageKey = toPageKey(route);
  const shownKey = useRef(pageKey);
  useEffect(() => {
    if (shownKey.current === pageKey) return;
    shownKey.current = pageKey;
    scrollTo(0, 0);
    document.getElementById("page-title")?.focus({ preventScroll: true });
  }, [pageKey]);
}

function UnreadShell({ feed: { state, refresh } }: { feed: OverviewFeed }) {
  const [isBusy, setIsBusy] = useState(false);
  const tryAgain = async () => {
    setIsBusy(true);
    await refresh();
    setIsBusy(false);
  };
  return (
    <div class="app">
      <header class="sidebar"><Brand /><Skeleton rows={4} label="" /></header>
      <main class="main">
        <header class="topbar"><h1 id="page-title" tabIndex={-1}>{state.kind === "failed" ? "Can't reach Receptor" : "Connecting…"}</h1></header>
        <div class="content">
          {state.kind === "failed"
            ? <div class="panel empty" role="alert"><p class="what">No reply from Receptor.</p><p>Check your internet connection, then try again.</p><Button isBusy={isBusy} onPress={() => void tryAgain()}>Try again</Button></div>
            : <Skeleton rows={6} label="Reading your phones and agents" />}
        </div>
      </main>
    </div>
  );
}

export function App() {
  const route = parsePageRoute(usePathname());
  const feed = useOverviewFeed();
  const nowMs = useNow(feed.skewMs);
  const [notice, say] = useState<Notice | null>(null);
  const [question, askFirst] = useState<Question | null>(null);
  const [isMenuOpen, setIsMenuOpen] = useState(false);
  usePageFocus(route);
  const closeMenu = useCallback(() => setIsMenuOpen(false), []);
  const parts = useMemo(() => ({
    isMenuOpen, openMenu: () => setIsMenuOpen(true), strip: <><OutOfDateStrip /><NoticeStrip notice={notice} /></>,
  }), [isMenuOpen, notice]);
  if (feed.state.kind !== "read") return <UnreadShell feed={feed} />;
  const { overview, isOutOfDate } = feed.state;
  const owner: Owner = { overview, isOutOfDate, nowMs, style: STYLE, refresh: feed.refresh, say, askFirst };
  const asked = question === null ? null : {
    ...question,
    onConfirm: async () => {
      const result = await question.onConfirm();
      await feed.refresh();
      say(result);
      return result;
    },
  };
  return (
    <OwnerContext.Provider value={owner}>
      <ShellContext.Provider value={parts}>
        <div class="app">
          <a class="skip" href="#page-title">Skip to content</a>
          <Sidebar route={route} />
          <PageBody route={route} />
        </div>
        {isMenuOpen && <Drawer route={route} onClose={closeMenu} />}
        {asked !== null && <ConfirmDialog question={asked} onClose={() => askFirst(null)} />}
      </ShellContext.Provider>
    </OwnerContext.Provider>
  );
}
