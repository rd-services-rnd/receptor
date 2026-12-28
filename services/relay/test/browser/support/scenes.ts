import { AgentState, ApiPath, PhoneReadFailure } from "../../../src/api/owner-api.ts";
import type { Dashboard, DashboardSetup } from "./dashboard-world.ts";
import { reply } from "./dashboard-world.ts";
import { AGENTS, buildAgent, buildManyAgents, buildManyPhones, buildOverview, buildPhone, buildUsage, CLAUDE, CLAUDE_OLD, CLAUDE_CODE, OFFLINE_TABLET, IPHONE, PIXEL, SHARED_CLAUDE, TABLET, UNFINISHED } from "./owner-api-fixtures.ts";

export interface Scene {
  name: string;
  setup: DashboardSetup;
  isFullPage?: boolean;
  isShownWide?: boolean;
  act?: (dashboard: Dashboard) => Promise<void>;
}

const press = (name: string | RegExp) => async ({ page }: Dashboard) => {
  await page.getByRole("button", { name }).first().click();
};

const SHARED = buildOverview({
  phones: [...buildOverview().phones, buildPhone({ id: IPHONE, name: "iPhone", platform: "ios", refusals: {} })],
  agents: [SHARED_CLAUDE, ...AGENTS.filter(({ id }) => id !== CLAUDE && id !== CLAUDE_OLD && id !== UNFINISHED)],
});

export function listScenes(): Scene[] {
  return [
    { name: "all-phones", setup: {}, isShownWide: true },
    { name: "all-phones-loading", setup: { answers: { [ApiPath.Overview]: () => "never" } } },
    { name: "all-phones-unreachable", setup: { answers: { [ApiPath.Overview]: () => "unreachable" } } },
    { name: "all-phones-first-run", setup: { overview: buildOverview({ phones: [], agents: [], usage: buildUsage({ callsToday: 0, bytesThisMonth: 0 }) }) } },
    { name: "all-phones-no-agents", setup: { overview: buildOverview({ agents: [] }) } },
    { name: "all-phones-limit", setup: { overview: buildOverview({ usage: buildUsage({ callsToday: 500 }) }) } },
    { name: "all-phones-no-limits", setup: { overview: buildOverview({ hasPlans: false, usage: buildUsage({ limits: null, planName: null }) }) } },
    { name: "all-phones-many", setup: { overview: buildOverview({ phones: buildManyPhones(10), agents: buildManyAgents(60) }) } },
    { name: "all-phones-pause-every", setup: {}, isFullPage: false, act: press("Pause every phone") },
    { name: "agents", setup: { path: "/agents" } },
    { name: "agents-empty", setup: { path: "/agents", overview: buildOverview({ agents: [] }) } },
    { name: "agents-many", setup: { path: "/agents", overview: buildOverview({ agents: buildManyAgents(60) }) }, isFullPage: false },
    { name: "agents-unused", setup: { path: "/agents", overview: buildOverview({ agents: buildManyAgents(60) }) }, isFullPage: false, act: async (dashboard) => { await press(/^Select \d+ unused/)(dashboard); await press("Remove…")(dashboard); } },
    { name: "agents-selected", setup: { path: "/agents", overview: buildOverview({ agents: buildManyAgents(60) }) }, isFullPage: false, act: press(/^Select \d+ unused/) },
    { name: "agent", setup: { path: `/agents/${CLAUDE}` } },
    { name: "agents-shared", setup: { path: "/agents", overview: SHARED } },
    { name: "agent-sign-ins", setup: { path: `/agents/${CLAUDE}`, overview: SHARED } },
    { name: "agent-sign-out", setup: { path: `/agents/${CLAUDE}`, overview: SHARED }, isFullPage: false, act: press(/^Sign out, signed in 13 Dec/) },
    { name: "agent-signed-out", setup: { path: `/agents/${CLAUDE_OLD}` } },
    { name: "agent-ending", setup: { path: `/agents/${CLAUDE}`, overview: buildOverview({ agents: [buildAgent({ state: AgentState.Ending, endingPhoneIds: [TABLET] }), ...AGENTS.slice(1)] }) } },
    { name: "agent-unfinished", setup: { path: `/agents/${UNFINISHED}` } },
    { name: "agent-unknown", setup: { path: "/agents/ffffffffffffffffffffffffffffffff" } },
    { name: "agent-rename", setup: { path: `/agents/${CLAUDE_CODE}` }, isFullPage: false, act: press(/^Rename/) },
    { name: "agent-disconnect", setup: { path: `/agents/${CLAUDE}` }, isFullPage: false, act: press("Disconnect") },
    { name: "phone", setup: { path: `/phones/${PIXEL}` }, isShownWide: true },
    { name: "phone-offline", setup: { path: `/phones/${TABLET}`, overview: buildOverview({ phones: [...buildOverview().phones.slice(0, 1), { ...OFFLINE_TABLET, agentsToDrop: 2 }] }) } },
    { name: "phone-loading", setup: { path: `/phones/${PIXEL}`, answers: { [ApiPath.PhoneConnections]: () => "never" } } },
    { name: "phone-no-answer", setup: { path: `/phones/${PIXEL}`, answers: { [ApiPath.PhoneConnections]: reply({ kind: "failed", reason: PhoneReadFailure.NoAnswer }) } } },
    { name: "phone-private", setup: { path: `/phones/${PIXEL}`, answers: { [ApiPath.PhoneConnections]: reply({ kind: "failed", reason: PhoneReadFailure.Private }) } } },
    { name: "phone-unknown", setup: { path: "/phones/ffffffffffff" } },
    { name: "phone-edit", setup: { path: `/phones/${PIXEL}` }, isFullPage: false, act: press("Edit phone") },
    { name: "phone-activity", setup: { path: `/phones/${PIXEL}/activity` }, isFullPage: false },
    { name: "phone-activity-entry", setup: { path: `/phones/${PIXEL}/activity` }, isFullPage: false, act: press("Sent a text") },
    { name: "phone-activity-loading", setup: { path: `/phones/${PIXEL}/activity`, answers: { [ApiPath.PhoneActivity]: () => "never" } } },
    { name: "phone-activity-offline", setup: { path: `/phones/${TABLET}/activity` } },
    { name: "phone-history", setup: { path: `/phones/${PIXEL}/history` } },
    { name: "link-phone", setup: { path: "/link-phone" } },
    { name: "plan", setup: { path: "/plan" } },
    { name: "settings", setup: { path: "/settings" } },
    { name: "missing", setup: { path: "/nowhere" } },
    { name: "menu", setup: { width: 390, height: 844 }, isFullPage: false, act: async ({ page }) => { await page.getByRole("button", { name: "Menu", exact: true }).click(); } },
  ];
}
