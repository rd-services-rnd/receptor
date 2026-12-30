import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Browser } from "playwright-core";
import { AgentState, ApiPath, PhoneReadFailure } from "../../src/api/owner-api.ts";
import { Dashboard, type DashboardSetup, cutOffAll, launchBrowser, onDashboard, reply } from "./support/dashboard-world.ts";
import { AGENTS, buildAgent, buildOverview, buildPhone, buildUsage, CLAUDE, NOW_MS, PIXEL, PLANS, TABLET } from "./support/owner-api-fixtures.ts";

const HIDDEN = "\u202Eevil\u200B<img src=x onerror=alert(1)>";
const PAST_FRESH_MS = 3_100;

let browser: Browser;
before(async () => { browser = await launchBrowser(); });
after(() => browser.close());

async function comeBack({ page }: Dashboard): Promise<void> {
  await page.waitForTimeout(PAST_FRESH_MS);
  await page.evaluate(() => window.dispatchEvent(new Event("focus")));
}

test("the first read says Connecting, a failed one says what to do, and Try again recovers", async () => {
  await onDashboard(browser, { answers: { [ApiPath.Overview]: () => "never" } }, ({ page }) => page.getByRole("heading", { level: 1, name: "Connecting…" }).waitFor());
  await onDashboard(browser, { answers: { [ApiPath.Overview]: () => "unreachable" } }, async ({ page, answers }) => {
    await page.getByRole("heading", { level: 1, name: "Can't reach Receptor" }).waitFor();
    await page.getByText("Check your internet connection, then try again.").waitFor();
    answers[ApiPath.Overview] = reply(buildOverview());
    await page.getByRole("button", { name: "Try again" }).click();
    await page.getByRole("heading", { level: 1, name: "All phones" }).waitFor();
  });
});

test("a later failed read keeps the page, says since when it is out of date, and clears when it recovers", async () => {
  await onDashboard(browser, {}, async (dashboard) => {
    const { page, answers } = dashboard;
    await page.getByRole("heading", { level: 1, name: "All phones" }).waitFor();
    answers[ApiPath.Overview] = () => "unreachable";
    await comeBack(dashboard);
    await page.getByText(/^Out of date since \d/).waitFor();
    assert.ok(await page.getByRole("link", { name: "Pixel 9", exact: true }).count() > 0);
    answers[ApiPath.Overview] = reply(buildOverview());
    await page.getByRole("button", { name: "Try again" }).click();
    await page.getByText(/^Out of date since/).waitFor({ state: "detached" });
  });
});

test("a session that ended sends every page to sign in and back", async () => {
  await onDashboard(browser, { path: `/phones/${PIXEL}/activity`, answers: { [ApiPath.PhoneActivity]: reply({ error: "sign_in_required" }, 401) } }, async ({ page, left }) => {
    await page.getByRole("heading", { name: "Elsewhere" }).waitFor();
    assert.equal(left[0], `GET /signin?next=${encodeURIComponent(`/phones/${PIXEL}/activity`)}`);
  });
});

const EMPTY_PLACES: [string, DashboardSetup, string, RegExp][] = [
  ["account deletion leaves direct connections alone", { path: "/settings" }, "Settings", /Ends access through your Receptor address.*Disconnect everything/],
  ["a first phone needs no link code", { overview: buildOverview({ phones: [], agents: [] }) }, "All phones", /You don't need a code/],
  ["an offline phone without an account list", { path: `/phones/${PIXEL}`, overview: buildOverview({ hasAgents: false, agents: [], phones: [buildPhone({ isConnected: false })] }) }, "Pixel 9", /Agent list unavailable/],
  ["an unknown address", { path: "/nowhere" }, "Page not found", /There's no page at this address/],
  ["an unknown phone", { path: "/phones/ffffffffffff" }, "Phone not found", /No phone with this address/],
  ["an unknown agent", { path: "/agents/ffffffffffffffffffffffffffffffff" }, "Agent not found", /isn't|no agent/i],
  ["an account with no agents", { overview: buildOverview({ agents: [] }) }, "All phones", /Connect an agent/],
  ["a relay that keeps no agent list", { path: "/agents", overview: buildOverview({ hasAgents: false, agents: [] }) }, "Agents", /Agents aren't listed here/],
  ["a used-up day", { overview: buildOverview({ usage: buildUsage({ callsToday: 500 }) }) }, "All phones", /Today's calls are used up/],
  ["a used-up month", { overview: buildOverview({ usage: buildUsage({ bytesThisMonth: 1_000_000_000 }) }) }, "All phones", /This month's data is used up/],
  ["a phone that has never connected", { path: `/phones/${PIXEL}`, overview: buildOverview({ agents: [], phones: [buildPhone({ isConnected: false, lastSeenAtMs: null })] }) }, "Pixel 9", /Waiting for Pixel 9 to connect/],
  ["a phone with no Activity", { path: `/phones/${PIXEL}/activity`, answers: { [ApiPath.PhoneActivity]: reply({ kind: "read", atMs: NOW_MS, entries: [], hasMore: false }) } }, "Pixel 9", /Nothing in Activity yet/],
  ["a phone with no connection history", { path: `/phones/${PIXEL}/history`, answers: { [ApiPath.PhoneHistory]: reply({ records: [] }) } }, "Pixel 9", /No slow or failed requests in the last 7 days/],
];

for (const [place, setup, title, text] of EMPTY_PLACES) {
  test(`${place} is explained in place`, () => onDashboard(browser, setup, async ({ page, problems }) => {
    await page.getByRole("heading", { level: 1, name: title }).waitFor();
    await page.getByRole("main").getByText(text).first().waitFor();
    assert.match(await page.title(), new RegExp(`^${title}`));
    assert.deepEqual(problems.filter((problem) => !/404/.test(problem)), []);
  }));
}

test("names from outside are shown as text, with nothing hidden in them", async () => {
  const overview = buildOverview({ agents: [buildAgent({ appName: HIDDEN })], phones: [buildPhone({ name: HIDDEN })] });
  await onDashboard(browser, { path: `/agents/${CLAUDE}`, overview }, async ({ page, problems }) => {
    await page.getByRole("heading", { level: 1 }).waitFor();
    assert.equal(await page.locator("img").count(), 0);
    assert.doesNotMatch(await page.locator("body").innerText(), /[\u202E\u200B]/);
    assert.deepEqual(problems, []);
  });
});

test("a reply that never came is said to be unknown, not failed", async () => {
  await onDashboard(browser, { path: `/agents/${CLAUDE}`, answers: { [ApiPath.DisconnectAgents]: () => "unreachable" } }, async ({ page }) => {
    await page.getByRole("button", { name: "Disconnect", exact: true }).click();
    await page.getByRole("dialog").getByRole("button", { name: "Disconnect", exact: true }).click();
    await page.getByRole("status").getByText("Check whether it changed, then try again.").waitFor();
  });
});

test("agents past one request's limit are disconnected in parts, with one result", async () => {
  const agents = Array.from({ length: 130 }, (_, at) => buildAgent({ id: at.toString(16).padStart(32, "0"), lastUsedAtMs: null }));
  await onDashboard(browser, { path: "/agents", overview: buildOverview({ agents }), answers: { [ApiPath.DisconnectAgents]: cutOffAll } }, async (dashboard) => {
    const { page } = dashboard;
    await page.getByRole("checkbox", { name: "Select every agent shown" }).check();
    await page.getByRole("button", { name: "Disconnect…" }).click();
    await page.getByRole("button", { name: "Disconnect 130 agents" }).click();
    await page.getByText("130 agents can't use your phones any more.").waitFor();
    assert.deepEqual(dashboard.listCommands().map(({ body }) => (body as { agentIds: string[] }).agentIds.length), [100, 30]);
  });
});

test("the plans show the owner's own plan first, and a relay without plans shows usage alone", async () => {
  await onDashboard(browser, { path: "/plan" }, async ({ page, problems }) => {
    const columns = page.getByRole("main").getByRole("listitem");
    await columns.first().waitFor();
    assert.equal(await columns.count(), 1 + PLANS.offers.length);
    assert.match(await columns.first().innerText(), /Your plan/);
    assert.deepEqual(problems, []);
  });
  await onDashboard(browser, { path: "/plan", overview: buildOverview({ hasPlans: false, usage: buildUsage({ planName: null, limits: null }) }) }, async (dashboard) => {
    await dashboard.page.getByRole("heading", { level: 1, name: "Usage", exact: true }).waitFor();
    assert.equal(dashboard.requests.some(({ path }) => path === ApiPath.Plans), false);
  });
});

test("the appearance chosen is applied and kept", async () => {
  await onDashboard(browser, { path: "/settings" }, async ({ page }) => {
    await page.getByRole("button", { name: "Dark" }).click();
    assert.equal(await page.evaluate(() => document.documentElement.className), "dark");
    await page.reload();
    await page.getByRole("heading", { level: 1, name: "Settings" }).waitFor();
    assert.equal(await page.evaluate(() => document.documentElement.className), "dark");
    assert.equal(await page.getByRole("button", { name: "Dark" }).getAttribute("aria-pressed"), "true");
  });
});

test("adding a phone to an agent is an ordinary form that leaves the page", async () => {
  const agent = { ...AGENTS[0], phones: AGENTS[0].phones.slice(0, 1) };
  await onDashboard(browser, { path: `/agents/${CLAUDE}`, overview: buildOverview({ agents: [agent] }), answers: { [ApiPath.AddAgentPhone]: reply({}) } }, async (dashboard) => {
    await dashboard.page.getByRole("button", { name: "Add a phone" }).click();
    await dashboard.page.waitForURL(`**${ApiPath.AddAgentPhone}`);
    assert.equal(dashboard.listCommands()[0].body, `agent=${CLAUDE}`);
  });
});

test("an unread phone never reports an empty agent list", async () => {
  for (const isConnected of [false, true]) {
    const overview = buildOverview({ agents: [], phones: [buildPhone({ isConnected })] });
    const answers = { [ApiPath.PhoneConnections]: reply({ kind: "failed", reason: PhoneReadFailure.NoAnswer }) };
    await onDashboard(browser, { path: `/phones/${PIXEL}`, overview, answers }, async ({ page }) => {
      if (isConnected) await page.getByText(/No reply from Pixel 9/).waitFor();
      await page.locator(".empty .what").waitFor();
      const text = await page.getByRole("main").innerText();
      assert.match(text, /No agents through your Receptor address/);
      assert.match(text, /check.*Agents on the phone/i);
      assert.doesNotMatch(text, /No agent uses|Agents\s*0/);
    });
  }
});

test("only a signed-in agent offers to add the phone after an empty read", async () => {
  for (const state of [AgentState.SignedIn, AgentState.SignedOut, AgentState.SigningIn]) {
    const agent = buildAgent({ state, phones: [{ phoneId: TABLET, device: "tablet", isSignedOut: false }] });
    const answers = { [ApiPath.PhoneConnections]: reply({ kind: "read", atMs: NOW_MS, connections: [] }) };
    await onDashboard(browser, { path: `/phones/${PIXEL}`, overview: buildOverview({ agents: [agent] }), answers }, async ({ page }) => {
      await page.getByText(/Read from Pixel 9/).waitFor();
      const text = await page.locator(".empty").innerText();
      assert.match(text, /No agent uses Pixel 9/);
      assert.equal(text.includes("Add a phone"), state === AgentState.SignedIn);
      assert.equal(text.includes("Reconnect"), state === AgentState.SignedOut);
    });
  }
});

test("an agent whose only phone was replaced says when the wait ends and still offers to add a phone", async () => {
  const waiting = buildAgent({ phones: [], signInEndsAtMs: NOW_MS + 20 * 3_600_000 });
  await onDashboard(browser, { path: `/agents/${CLAUDE}`, overview: buildOverview({ agents: [waiting] }) }, async ({ page }) => {
    await page.getByRole("heading", { name: "Waiting for a phone" }).waitFor();
    const text = await page.getByRole("main").innerText();
    assert.match(text, /Add a phone before the wait ends, or it disconnects\./);
    assert.match(text, /Wait ends/);
    assert.doesNotMatch(text, /Sign-in ends|unless it's used/);
    await page.getByRole("button", { name: "Add a phone" }).first().waitFor();
  });
});

test("new phones sign in without a code and account transfers explain the move", async () => {
  await onDashboard(browser, { path: "/link-phone" }, async ({ page }) => {
    await page.getByRole("heading", { name: "Link a phone" }).waitFor();
    const text = await page.getByRole("main").innerText();
    assert.match(text, /same account/);
    assert.match(text, /All phones/);
    assert.match(text, /Switch account/);
    assert.match(text, /moves the phone/);
  });
});

test("the agent count stays unknown while the phone is answering", async () => {
  const answers = { [ApiPath.PhoneConnections]: () => "never" as const };
  await onDashboard(browser, { path: `/phones/${PIXEL}`, overview: buildOverview({ agents: [] }), answers }, async ({ page }) => {
    await page.getByText(/Reading from Pixel 9/).waitFor();
    assert.doesNotMatch(await page.getByRole("main").innerText(), /No agent uses|Agents\s*0|No agents through/);
  });
});
