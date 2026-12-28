import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Browser } from "playwright-core";
import { Dashboard, launchBrowser } from "./support/dashboard-world.ts";
import { listScenes } from "./support/scenes.ts";
import { listCrampedTargets } from "./support/tap-targets.ts";

let browser: Browser;
before(async () => { browser = await launchBrowser(); });
after(() => browser.close());

for (const { name, setup, act } of listScenes()) {
  test(`on a phone, everything tapped in ${name} is 44 px high or has that much room`, async () => {
    const dashboard = await Dashboard.open(browser, { ...setup, width: 390, height: 844 });
    try {
      await dashboard.page.getByRole("heading", { level: 1 }).waitFor();
      await act?.(dashboard);
      await dashboard.page.waitForTimeout(100);
      assert.deepEqual(await listCrampedTargets(dashboard.page), []);
    } finally { await dashboard.close(); }
  });
}
