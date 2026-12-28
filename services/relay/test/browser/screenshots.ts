import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import { Dashboard, launchBrowser } from "./support/dashboard-world.ts";
import { listScenes } from "./support/scenes.ts";

const WIDTHS = [1440, 820, 390];
const WIDE = 1920;
const HEIGHTS: Record<number, number> = { [WIDE]: 1080, 1440: 900, 820: 1100, 390: 844 };

const [folder, only = ""] = process.argv.slice(2);
if (folder === undefined) throw new Error("Give the folder to write the pictures to");
await mkdir(folder, { recursive: true });
const browser = await launchBrowser();
for (const scene of listScenes().filter(({ name }) => new RegExp(only).test(name))) {
  for (const width of scene.isShownWide ? [WIDE, ...WIDTHS] : WIDTHS) {
    const dashboard = await Dashboard.open(browser, { ...scene.setup, width, height: HEIGHTS[width] });
    await scene.act?.(dashboard);
    await dashboard.page.waitForTimeout(150);
    for (const colorScheme of ["light", "dark"] as const) {
      await dashboard.page.emulateMedia({ colorScheme });
      await dashboard.page.screenshot({ path: join(folder, `${scene.name}-${width}-${colorScheme}.png`), fullPage: scene.isFullPage ?? true });
    }
    await dashboard.close();
  }
  console.log(scene.name);
}
await browser.close();
