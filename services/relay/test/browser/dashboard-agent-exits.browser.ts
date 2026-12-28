import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Browser, Page } from "playwright-core";
import { ApiPath } from "../../src/api/owner-api.ts";
import { type ApiAnswer, type ApiHandler, cutOffAll, launchBrowser, onDashboard } from "./support/dashboard-world.ts";
import { AGENTS, buildOverview, CLAUDE, CLAUDE_OLD, CONNECTIONS_READ, PIXEL, UNFINISHED } from "./support/owner-api-fixtures.ts";

const LONG_EMAIL = "a.very.long.address.that.does.not.fit.beside.a.button@example.com";

let browser: Browser;
before(async () => { browser = await launchBrowser(); });
after(() => browser.close());

async function select(page: Page, ...names: string[]): Promise<void> {
  for (const name of names) await page.getByRole("checkbox", { name }).check();
}

for (const [state, id, name, note] of [["signed-out", CLAUDE_OLD, "Claude (81c4d0)", "Removes it from your account and your phones."], ["unfinished", UNFINISHED, "Claude (e5f6a7)", "Removes it from your account."]]) {
  test(`a ${state} agent is removed, with the same command as a disconnect`, () => onDashboard(browser, { path: `/agents/${id}`, answers: { [ApiPath.DisconnectAgents]: cutOffAll } }, async (dashboard) => {
    const { page } = dashboard;
    await page.getByText(note, { exact: true }).waitFor();
    assert.equal(await page.getByRole("complementary").getByRole("button", { name: "Disconnect" }).count(), 0);
    await page.getByRole("complementary").getByRole("button", { name: "Remove", exact: true }).click();
    await page.getByRole("dialog", { name: `Remove ${name}?` }).getByRole("button", { name: "Remove", exact: true }).click();
    await page.getByText(`Removed ${name}.`).waitFor();
    assert.deepEqual(dashboard.listCommands().map(({ path, body }) => [path, body]), [[ApiPath.DisconnectAgents, { agentIds: [id] }]]);
  }));
}

test("an agent that went away while the page was open is said to be gone, not disconnected", async () => {
  const alreadyGone: ApiHandler = ({ body }) => ({ body: { agents: (body as { agentIds: string[] }).agentIds.map((agentId) => ({ agentId, isFound: false, isCutOff: false, phones: [] })) } });
  await onDashboard(browser, { path: `/agents/${CLAUDE}`, answers: { [ApiPath.DisconnectAgents]: alreadyGone } }, async ({ page }) => {
    await page.getByRole("complementary").getByRole("button", { name: "Disconnect", exact: true }).click();
    await page.getByRole("dialog", { name: "Disconnect Claude (3f9a2b)?" }).getByRole("button", { name: "Disconnect", exact: true }).click();
    await page.getByText("This agent isn't connected any more.").waitFor();
    assert.equal(await page.getByText("can't use").count(), 0);
  });
});

test("a selection is disconnected when every agent in it is signed in, and removed when any isn't", async () => {
  await onDashboard(browser, { path: "/agents", answers: { [ApiPath.DisconnectAgents]: cutOffAll } }, async (dashboard) => {
    const { page } = dashboard;
    const bar = page.getByRole("region", { name: "Selected agents" });
    await select(page, "Select Claude (3f9a2b)");
    assert.equal(await bar.getByRole("button", { name: "Disconnect…" }).count(), 1);
    await select(page, "Select Claude (81c4d0)");
    assert.equal(await bar.getByRole("button", { name: "Disconnect…" }).count(), 0);
    await bar.getByRole("button", { name: "Remove…" }).click();
    await page.getByRole("dialog", { name: "Remove 2 agents?" }).getByRole("button", { name: "Remove 2 agents" }).click();
    await page.getByText("Removed 2 agents.").waitFor();
    assert.deepEqual(dashboard.listCommands().map(({ path, body }) => [path, body]), [[ApiPath.DisconnectAgents, { agentIds: [CLAUDE, CLAUDE_OLD] }]]);
  });
});

test("the Agents tab counts the rows in its table, before the phone answers and after", async () => {
  const answer = Promise.withResolvers<ApiAnswer>();
  await onDashboard(browser, { path: `/phones/${PIXEL}`, answers: { [ApiPath.PhoneConnections]: () => answer.promise } }, async ({ page }) => {
    const tab = page.getByRole("navigation", { name: "Pixel 9" }).getByRole("link", { name: /^Agents/ });
    const countRows = async () => await page.getByRole("table").getByRole("row").count() - 1;
    await page.getByRole("table").waitFor();
    assert.deepEqual([await tab.innerText(), await countRows()], ["Agents4", 4]);
    answer.resolve({ body: CONNECTIONS_READ });
    await page.getByText("Agents marked Only on this phone aren't listed on the Agents page.").waitFor();
    assert.deepEqual([await tab.innerText(), await countRows()], ["Agents5", 5]);
  });
});

test("the account's address is shown and read out in full, however long it is", async () => {
  await onDashboard(browser, { overview: buildOverview({ agents: AGENTS, accountLabel: LONG_EMAIL }) }, async ({ page }) => {
    const email = page.getByRole("navigation", { name: "Dashboard" }).getByText(LONG_EMAIL, { exact: true });
    await email.waitFor();
    assert.equal(await email.getAttribute("title"), LONG_EMAIL);
    assert.equal(await email.evaluate((element) => element.scrollWidth <= element.clientWidth && element.scrollHeight <= element.clientHeight), true);
  });
});
