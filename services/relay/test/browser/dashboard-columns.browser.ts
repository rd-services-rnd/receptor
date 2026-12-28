import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Browser, Page } from "playwright-core";
import { AgentState } from "../../src/api/owner-api.ts";
import { listBrokenWords } from "./support/broken-words.ts";
import { Dashboard, launchBrowser } from "./support/dashboard-world.ts";
import { AGENTS, buildAgent, buildOverview, buildPhone, CLAUDE, PIXEL } from "./support/owner-api-fixtures.ts";

const SPARE = "d1e2f3a4b5c6";
const GONE = ["e1f2a3b4c5d6", "f1a2b3c4d5e6"];
const WIDTHS = [1024, 1280, 1440];
const SPARE_NAME = "The spare Pixel 7a that lives in the kitchen drawer by the door";

let browser: Browser;
before(async () => { browser = await launchBrowser(); });
after(() => browser.close());

function buildAgentsWithLongPhones(spareName: string) {
  const onGonePhones = GONE.map((phoneId) => ({ phoneId, device: "old", isSignedOut: true }));
  return buildOverview({
    phones: [buildPhone(), buildPhone({ id: SPARE, name: spareName })],
    agents: [
      buildAgent({ state: AgentState.SignedOut, phones: onGonePhones }),
      ...[AgentState.SignedIn, AgentState.SigningIn, AgentState.Ending].map((state, at) => buildAgent({ ...AGENTS[at + 1], state, phones: onGonePhones })),
      buildAgent({ ...AGENTS[4], state: AgentState.SignedIn, phones: [{ phoneId: PIXEL, device: "pixel-9", isSignedOut: false }, { phoneId: SPARE, device: "spare", isSignedOut: true }] }),
    ],
  });
}

async function assertTableFits(page: Page): Promise<void> {
  const box = page.locator(".table-box").first();
  assert.ok(await box.evaluate(({ scrollWidth, clientWidth }) => scrollWidth <= clientWidth), "The table is wider than its box");
}

for (const width of WIDTHS) {
  for (const [place, path] of [["with the details panel open", `/agents/${CLAUDE}`], ["on its own", "/agents"]]) {
    test(`the agents table ${place} keeps every status and phone word whole and every column in view with long phone names at ${width} px`, async () => {
      const dashboard = await Dashboard.open(browser, { path, width, overview: buildAgentsWithLongPhones(SPARE_NAME) });
      try {
        const states = dashboard.page.locator("td .state");
        await states.first().waitFor({ state: "attached" });
        assert.equal(await states.count(), AGENTS.length - 1);
        assert.deepEqual(await listBrokenWords(states), []);
        assert.deepEqual(await listBrokenWords(dashboard.page.locator(".phones-cell")), []);
        await assertTableFits(dashboard.page);
      } finally { await dashboard.close(); }
    });
  }
}

for (const width of [...WIDTHS, 390]) {
  test(`a phone's name without spaces stays inside the agents table at ${width} px`, async () => {
    const dashboard = await Dashboard.open(browser, { path: width < 1100 ? "/agents" : `/agents/${CLAUDE}`, width, overview: buildAgentsWithLongPhones("P".repeat(64)) });
    try {
      await dashboard.page.locator(".table-box").first().waitFor();
      await assertTableFits(dashboard.page);
    } finally { await dashboard.close(); }
  });
}
