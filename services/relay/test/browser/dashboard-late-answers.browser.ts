import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Browser } from "playwright-core";
import { ApiPath, PhoneReadFailure, type PhoneConnection } from "../../src/api/owner-api.ts";
import { type ApiAnswer, type DashboardSetup, launchBrowser, onDashboard, reply } from "./support/dashboard-world.ts";
import { AGENTS, buildConnection, buildOverview, buildPhone, NOW_MS, PIXEL, TABLET } from "./support/owner-api-fixtures.ts";

const TWO_PHONES = buildOverview({ agents: AGENTS, phones: [buildPhone(), buildPhone({ id: TABLET, name: "Galaxy Tab S9" })] });
const HOSTILE = "\u202Eevil<img src=x onerror=alert(1)>";

let browser: Browser;
before(async () => { browser = await launchBrowser(); });
after(() => browser.close());

const listed = (...connections: PhoneConnection[]): ApiAnswer => ({ body: { kind: "read", atMs: NOW_MS, connections } });
const onlyOnPhone = (name: string) => buildConnection({ ref: "p7q8r9", agentId: null, name });

test("an answer that comes after the owner left its phone is dropped, and coming back reads again", async () => {
  const first = Promise.withResolvers<ApiAnswer>();
  let pixelReads = 0;
  const answer = ({ query }: { query: URLSearchParams }) => {
    if (query.get("phone") === TABLET) return listed(onlyOnPhone("Tablet agent"));
    return ++pixelReads === 1 ? first.promise : listed(onlyOnPhone("Newer agent"));
  };
  await onDashboard(browser, { path: `/phones/${PIXEL}`, overview: TWO_PHONES, answers: { [ApiPath.PhoneConnections]: answer } }, async ({ page }) => {
    const links = page.getByRole("navigation", { name: "Dashboard" });
    await links.getByRole("link", { name: /Galaxy Tab S9/ }).click();
    await page.getByRole("row", { name: /Tablet agent/ }).waitFor();
    first.resolve(listed(onlyOnPhone("Late agent")));
    await page.waitForTimeout(200);
    assert.equal(await page.getByText("Late agent").count(), 0);
    await links.getByRole("link", { name: /Pixel 9/ }).click();
    await page.getByRole("row", { name: /Newer agent/ }).waitFor();
    assert.deepEqual([await page.getByText("Late agent").count(), await page.getByText("Tablet agent").count()], [0, 0]);
  });
});

test("Activity that couldn't be read says so once, and reading it again shows it", async () => {
  const answers: DashboardSetup["answers"] = { [ApiPath.PhoneActivity]: reply({ kind: "failed", reason: PhoneReadFailure.Unreadable }) };
  await onDashboard(browser, { path: `/phones/${PIXEL}/activity`, answers }, async ({ page, answers: live }) => {
    await page.getByText("Activity can't be shown right now").waitFor();
    live[ApiPath.PhoneActivity] = reply({ kind: "read", atMs: NOW_MS, entries: [], hasMore: false });
    await page.getByRole("button", { name: "Read again from Pixel 9" }).click();
    await page.getByText("Nothing in Activity yet").waitFor();
    assert.equal(await page.getByText("Activity can't be shown right now").count(), 0);
  });
});

test("a paused agent offers Disconnect only, and pausing is never drawn as the red action", async () => {
  const answer = reply({ kind: "read", atMs: NOW_MS, connections: [onlyOnPhone("Working agent"), { ...onlyOnPhone("Paused agent"), ref: "s1t2u3", isPaused: true }] });
  await onDashboard(browser, { path: `/phones/${PIXEL}`, overview: buildOverview({ agents: [] }), answers: { [ApiPath.PhoneConnections]: answer } }, async ({ page }) => {
    const buttonsOf = async (name: string) => (await page.getByRole("row", { name: new RegExp(name) }).getByRole("button").allInnerTexts());
    await page.getByRole("row", { name: /Paused agent/ }).waitFor();
    assert.deepEqual([await buttonsOf("Working agent"), await buttonsOf("Paused agent")], [["Pause", "Disconnect"], ["Disconnect"]]);
    const isRed = async (name: string) => /danger/.test(await page.getByRole("button", { name, exact: true }).getAttribute("class") ?? "");
    assert.deepEqual([await isRed("Pause Working agent"), await isRed("Pause Receptor"), await isRed("Disconnect Working agent"), await isRed("Disconnect every agent")], [false, false, true, true]);
  });
});

test("hostile Activity stays text in the list and in the entry", async () => {
  const entries = [{ seq: 9, ts: NOW_MS, action: HOSTILE, connection: "k3f9q2", detail: JSON.stringify({ line: HOSTILE, done: HOSTILE }), outcome: HOSTILE }, { seq: 8, ts: NOW_MS, action: "cmd", connection: "k3f9q2", detail: JSON.stringify({ line: HOSTILE, done: HOSTILE }), outcome: "exit 0" }];
  await onDashboard(browser, { path: `/phones/${PIXEL}/activity`, answers: { [ApiPath.PhoneActivity]: reply({ kind: "read", atMs: NOW_MS, entries, hasMore: false }) } }, async ({ page, problems }) => {
    for (const name of [/Other activity/, /evil/]) {
      await page.getByRole("table").getByRole("button", { name }).first().click();
      await page.getByRole("complementary").waitFor();
      assert.equal(await page.locator("img").count(), 0);
      assert.doesNotMatch(await page.locator("body").innerText(), /\u202E/);
      await page.keyboard.press("Escape");
    }
    assert.deepEqual(problems, []);
  });
});
