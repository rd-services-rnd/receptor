import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import { Dashboard, launchBrowser } from "./support/dashboard-world.ts";
import { SITE_PICTURES } from "./support/site-demo.ts";

const [folder] = process.argv.slice(2);
if (folder === undefined) throw new Error("Give the folder to write the pictures to");
await mkdir(folder, { recursive: true });
const browser = await launchBrowser();
for (const { name, mobileHeight, setup } of SITE_PICTURES) {
  for (const { suffix, width, height } of [{ suffix: "", width: 1200, height: 640 }, { suffix: "-mobile", width: 390, height: mobileHeight }]) {
    const dashboard = await Dashboard.open(browser, { ...setup, width, height, pixelRatio: 2 });
    await dashboard.page.waitForLoadState("networkidle");
    await dashboard.page.waitForTimeout(150);
    await dashboard.page.screenshot({ path: join(folder, `${name}${suffix}.png`) });
    if (dashboard.problems.length > 0) throw new Error(dashboard.problems.join("\n"));
    await dashboard.close();
  }
}
await browser.close();
