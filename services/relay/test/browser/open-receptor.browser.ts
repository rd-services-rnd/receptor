import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { CLAUDE, GATEWAY } from "./support/hosts.ts";
import { RelayWorld } from "./support/relay-world.ts";

const ON_PHONE = "Open Receptor and tap the number below.";
const ELSEWHERE = "Choose this number on your phone.";
const BROWSERS = {
  iPhone: "Mozilla/5.0 (iPhone; CPU iPhone OS 26_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Mobile/15E148 Safari/604.1",
  Android: "Mozilla/5.0 (Linux; Android 16; Pixel) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Mobile Safari/537.36",
  computer: "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
};

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const cases = [
  { browser: "iPhone", platform: "ios", isOnPhone: true },
  { browser: "Android", platform: "android", isOnPhone: true },
  { browser: "iPhone", platform: "android", isOnPhone: false },
  { browser: "computer", platform: "ios", isOnPhone: false },
] as const;

for (const { browser: name, platform, isOnPhone } of cases) {
  test(`a page on ${name} that waits for an ${platform} phone ${isOnPhone ? "opens Receptor" : "only shows the number"}`, async () => {
    const owner = world.createOwner();
    const phone = await owner.addPhone("Phone", { platform });
    phone.approval = "wait";
    const browser = await owner.openBrowser({ width: 390, height: 844, userAgent: BROWSERS[name] });
    const { page } = browser;
    try {
      await page.goto(GATEWAY + owner.createAgent(CLAUDE).buildAuthorizePath());
      await page.getByRole("button", { name: "Continue" }).click();
      await page.getByText("42").waitFor();
      assert.equal(await page.getByText(ON_PHONE).count(), isOnPhone ? 1 : 0);
      assert.equal(await page.getByText(ELSEWHERE).count(), isOnPhone ? 0 : 1);
      const links = page.getByRole("link", { name: "Open Receptor" });
      assert.deepEqual(await links.evaluateAll((all) => all.map((link) => link.getAttribute("href"))), isOnPhone ? ["app.receptor.broker://relay"] : []);
      assert.deepEqual(browser.problems, []);
    } finally { await browser.close(); }
  });
}
