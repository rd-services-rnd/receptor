import { createHash, randomBytes } from "node:crypto";
import { test } from "node:test";
import assert from "node:assert/strict";
import type { Page } from "playwright-core";
import { CLAUDE, AGENT_CALLBACK, GATEWAY, GATEWAY_HOST } from "./support/hosts.ts";
import type { OwnerBrowser } from "./support/owner-browser.ts";
import { RelayWorld, type TestOwner } from "./support/relay-world.ts";

const isBackInApp = (url: URL) => url.href.startsWith(AGENT_CALLBACK) && url.searchParams.has("code");

interface OwnRelay {
  world: RelayWorld;
  owner: TestOwner;
  browser: OwnerBrowser;
  page: Page;
  key: string;
}

async function onOwnRelay(auth: "key" | "none", run: (relay: OwnRelay) => Promise<void>): Promise<void> {
  const key = randomBytes(32).toString("hex");
  const hash = createHash("sha256").update(key).digest("hex");
  const vars = { PUBLIC_HOST: GATEWAY_HOST, OWNER_AUTH: auth, [auth === "key" ? "OWNER_KEY_HASH" : "SETUP_KEY_HASH"]: hash };
  const world = await RelayWorld.open({ isHosted: false, vars });
  try {
    const owner = world.createOwner();
    const browser = await owner.openBrowser({ isSignedIn: false });
    await run({ world, owner, browser, page: browser.page, key });
  } finally { await world.close(); }
}

async function signInWithKey(page: Page, label: string, key: string): Promise<void> {
  await page.getByLabel(label).fill(key);
  await page.locator("button[type=submit]").click();
}

async function approveOnOnlyPhone(page: Page): Promise<string> {
  await page.getByRole("heading", { name: "Choose phones" }).waitFor();
  assert.equal(await page.getByRole("checkbox", { name: "Pixel" }).isChecked(), true);
  await page.getByRole("button", { name: "Continue" }).click();
  await page.waitForURL(isBackInApp);
  return new URL(page.url()).searchParams.get("code")!;
}

test("a relay with a setup key connects an agent and offers no dashboard", () => onOwnRelay("none", async ({ world, owner, browser, page, key }) => {
  await world.enrolPhone("", { name: "Pixel" }, { key });
  const agent = owner.createAgent(CLAUDE);
  await page.goto(GATEWAY + agent.buildAuthorizePath());
  await signInWithKey(page, "Setup key", key);
  const tokens = await agent.redeem(await approveOnOnlyPhone(page));
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
  assert.deepEqual(browser.problems, []);
  assert.equal((await page.goto(`${GATEWAY}/agents`))?.status(), 404);
}));

test("a relay with an owner key connects an agent and shows it on the dashboard", () => onOwnRelay("key", async ({ world, owner, browser, page, key }) => {
  await page.goto(`${GATEWAY}/agents`);
  await signInWithKey(page, "Owner key", key);
  await page.getByRole("heading", { name: "Agents", level: 1 }).waitFor();
  const [session] = await browser.context.cookies(GATEWAY);
  await world.enrolPhone(`${session.name}=${session.value}`, { name: "Pixel" });
  const agent = owner.createAgent(CLAUDE);
  await page.goto(GATEWAY + agent.buildAuthorizePath());
  const tokens = await agent.redeem(await approveOnOnlyPhone(page));
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
  await page.goto(`${GATEWAY}/agents`);
  await page.getByRole("link", { name: /claude/i }).first().waitFor();
}));
