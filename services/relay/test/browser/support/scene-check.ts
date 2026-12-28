import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import type { Browser, Page } from "playwright-core";
import { Dashboard, launchBrowser } from "./dashboard-world.ts";
import { listScenes, type Scene } from "./scenes.ts";

const NARROW_SIZES = [{ width: 820, height: 1100 }, { width: 390, height: 844 }];
const STANDARDS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa", "best-practice"];
const EXPECTED_PROBLEMS: Partial<Record<string, RegExp>> = { missing: /404/, "all-phones-unreachable": /ERR_FAILED|Request failed/ };

interface AxeResult { violations: { id: string; nodes: { html: string; failureSummary?: string }[] }[] }

async function listViolations(page: Page): Promise<string[]> {
  const { violations } = await page.evaluate((tags) => (window as unknown as { axe: { run: (options: object) => Promise<AxeResult> } }).axe.run({ runOnly: tags }), STANDARDS);
  return violations.flatMap(({ id, nodes }) => nodes.map(({ html, failureSummary }) => `${id}: ${html.slice(0, 160)} ${failureSummary?.slice(0, 200)}`));
}

const measureOverflow = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);

async function checkScene(browser: Browser, axeSource: string, { name, setup, act }: Scene): Promise<void> {
  const dashboard = await Dashboard.open(browser, setup);
  const { page, problems } = dashboard;
  try {
    await page.getByRole("heading", { level: 1 }).waitFor();
    await act?.(dashboard);
    await page.evaluate(axeSource);
    for (const colorScheme of ["light", "dark"] as const) {
      await page.emulateMedia({ colorScheme });
      assert.deepEqual(await listViolations(page), [], `${name} ${colorScheme}`);
    }
    assert.ok(await measureOverflow(page) <= 0, `${name} overflows`);
    for (const size of NARROW_SIZES) {
      await page.setViewportSize(size);
      assert.ok(await measureOverflow(page) <= 0, `${name} overflows at ${size.width}`);
    }
    assert.deepEqual(await listViolations(page), [], `${name} narrow`);
    assert.deepEqual(problems.filter((problem) => EXPECTED_PROBLEMS[name]?.test(problem) !== true), [], name);
  } finally { await dashboard.close(); }
}

export function testScenes(isTested: (name: string) => boolean): void {
  let browser: Browser;
  let axeSource = "";
  before(async () => {
    axeSource = await readFile(createRequire(import.meta.url).resolve("axe-core/axe.min.js"), "utf8");
    browser = await launchBrowser();
  });
  after(() => browser.close());
  for (const scene of listScenes().filter(({ name }) => isTested(name))) {
    test(`${scene.name} meets the accessibility rules in both themes, fits every width and logs no problem`, () => checkScene(browser, axeSource, scene));
  }
}
