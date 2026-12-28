import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Browser, Page } from "playwright-core";
import { ApiPath, PhoneResult } from "../../src/api/owner-api.ts";
import { Dashboard, type DashboardSetup, launchBrowser, onDashboard } from "./support/dashboard-world.ts";
import { CLAUDE, PIXEL } from "./support/owner-api-fixtures.ts";

const TABS_IN_A_ROUND = 6;

let browser: Browser;
before(async () => { browser = await launchBrowser(); });
after(() => browser.close());

function onDashboardWithoutErrors(setup: DashboardSetup, check: (dashboard: Dashboard) => Promise<void>) {
  return onDashboard(browser, setup, async (dashboard) => {
    await check(dashboard);
    assert.deepEqual(dashboard.problems, []);
  });
}

const readFocus = (page: Page) => page.evaluate(() => {
  const focused = document.activeElement;
  return focused?.getAttribute("aria-label") ?? focused?.textContent?.trim() ?? "";
});

async function waitForFocus(page: Page, text: string): Promise<void> {
  await page.waitForFunction((wanted) => (document.activeElement?.getAttribute("aria-label") ?? document.activeElement?.textContent?.trim()) === wanted, text);
}

test("a question starts on Cancel, keeps focus inside, and gives it back on Escape and on Cancel", async () => {
  await onDashboardWithoutErrors({ path: `/agents/${CLAUDE}` }, async (dashboard) => {
    const { page } = dashboard;
    const opener = page.getByRole("button", { name: "Disconnect", exact: true });
    for (const leave of ["Escape", "Enter"]) {
      await opener.focus();
      await page.keyboard.press("Enter");
      await page.getByRole("dialog").waitFor();
      assert.equal(await readFocus(page), "Cancel");
      for (let step = 0; step < TABS_IN_A_ROUND; step++) {
        await page.keyboard.press("Tab");
        assert.equal(await page.evaluate(() => document.activeElement === document.body || document.activeElement?.closest("dialog") !== null), true);
      }
      await page.getByRole("dialog").getByRole("button", { name: "Cancel" }).focus();
      await page.keyboard.press(leave);
      await page.getByRole("dialog").waitFor({ state: "detached" });
      await waitForFocus(page, "Disconnect");
    }
    assert.deepEqual(dashboard.listCommands(), []);
  });
});

test("a pressed button shows its progress, can't be pressed twice, and Escape doesn't hide the wait", async () => {
  let answer = () => {};
  const wait = new Promise<void>((resolve) => { answer = resolve; });
  const pause = async () => { await wait; return { body: { phone: { phoneId: PIXEL, result: PhoneResult.Done } } }; };
  await onDashboardWithoutErrors({ path: `/phones/${PIXEL}`, answers: { [ApiPath.Pause]: pause } }, async (dashboard) => {
    const { page } = dashboard;
    await page.getByRole("button", { name: "Pause Receptor" }).click();
    await page.getByRole("dialog").getByRole("button", { name: "Pause Receptor" }).dblclick();
    const busy = page.getByRole("dialog").getByRole("button", { name: "Pausing…" });
    await busy.waitFor();
    assert.equal(await busy.getAttribute("aria-disabled"), "true");
    await page.keyboard.press("Escape");
    assert.equal(await page.getByRole("dialog").count(), 1);
    answer();
    await page.getByRole("dialog").waitFor({ state: "detached" });
    await page.getByRole("status").getByText("Paused Receptor on Pixel 9.").waitFor();
    assert.equal(dashboard.listCommands().length, 1);
  });
});

test("an agent opens from the keyboard with its details focused, and Escape returns to its row", async () => {
  await onDashboardWithoutErrors({ path: "/agents" }, async ({ page }) => {
    const row = page.locator(`#agent-${CLAUDE}`);
    await row.focus();
    await page.keyboard.press("Enter");
    await page.waitForURL(`**/agents/${CLAUDE}`);
    await page.waitForFunction(() => document.activeElement?.tagName === "H2");
    await page.keyboard.press("Escape");
    await page.waitForURL("**/agents");
    await page.waitForFunction((id) => document.activeElement?.id === id, `agent-${CLAUDE}`);
  });
});

test("Activity moves with the arrow keys and opens an entry", async () => {
  await onDashboardWithoutErrors({ path: `/phones/${PIXEL}/activity` }, async ({ page }) => {
    const first = page.locator(".activity-table .row-link").first();
    await first.focus();
    await page.keyboard.press("ArrowDown");
    assert.equal(await page.evaluate(() => document.activeElement?.id), "entry-499");
    await page.keyboard.press("Enter");
    await page.getByRole("complementary").waitFor();
    await page.keyboard.press("Escape");
    await page.waitForFunction(() => document.activeElement?.id === "entry-499");
  });
});

test("the menu opens on a narrow screen, closes on Escape, and closes when a page is chosen", async () => {
  await onDashboardWithoutErrors({ width: 390, height: 844 }, async ({ page }) => {
    const menu = page.getByRole("button", { name: "Menu", exact: true });
    await menu.focus();
    await page.keyboard.press("Enter");
    const drawer = page.getByRole("dialog", { name: "Menu" });
    await drawer.waitFor();
    await page.keyboard.press("Escape");
    await drawer.waitFor({ state: "detached" });
    await waitForFocus(page, "Menu");
    await menu.click();
    await drawer.getByRole("link", { name: "Settings" }).click();
    await drawer.waitFor({ state: "detached" });
    await page.getByRole("heading", { level: 1, name: "Settings" }).waitFor();
    await waitForFocus(page, "Settings");
  });
});

test("the first Tab offers a way past the menu, and every stop has a visible ring", async () => {
  await onDashboardWithoutErrors({}, async ({ page }) => {
    await page.getByRole("heading", { level: 1, name: "All phones" }).waitFor();
    await page.keyboard.press("Tab");
    assert.equal(await readFocus(page), "Skip to content");
    for (let step = 0; step < 20; step++) {
      await page.keyboard.press("Tab");
      const { name, hasRing } = await page.evaluate(() => {
        const focused = document.activeElement as HTMLElement;
        const ringed = [focused, focused.closest(".row")].filter((element) => element !== null).some((element) => getComputedStyle(element).outlineStyle !== "none");
        return { name: focused.outerHTML.slice(0, 120), hasRing: focused === document.body || ringed };
      });
      assert.ok(hasRing, name);
    }
  });
});
