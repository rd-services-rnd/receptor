import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { PagePath } from "../../src/api/owner-api.ts";
import { GATEWAY } from "./support/hosts.ts";
import type { OwnerBrowser } from "./support/owner-browser.ts";
import { RelayWorld } from "./support/relay-world.ts";

const ASSET = /\/assets\/[a-z]+-[A-Z0-9]{8}\.(?:js|css|svg)/g;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const openPages = (isSignedIn: boolean): Promise<OwnerBrowser> => world.createOwner().openBrowser({ isSignedIn });

test("the Worker serves the page, and its files come from the build with a year's cache", async () => {
  const html = await (await world.createOwner().get("/")).text();
  const assets = html.match(ASSET) ?? [];
  assert.equal(assets.length, 4);
  for (const path of assets) {
    const file = await world.fetch(GATEWAY + path);
    assert.deepEqual([file.status, file.headers.get("cache-control"), file.headers.get("x-content-type-options")], [200, "public, max-age=31536000, immutable", "nosniff"], path);
  }
  assert.doesNotMatch(html, /<style|<script>|style=|https?:/);
});

test("a file the build doesn't have is missing now and isn't remembered as missing", async () => {
  const file = await world.fetch(`${GATEWAY}/assets/dashboard-ZZZZZZZZ.js`);
  assert.equal(file.status, 404);
  assert.doesNotMatch(file.headers.get("cache-control") ?? "", /immutable|max-age=[1-9]/);
});

test("the page's file is never served at its own address", async () => {
  for (const path of ["/dashboard.html", "/client-files.json", "/_headers", "/dashboard"]) {
    const reply = await world.fetch(GATEWAY + path);
    assert.deepEqual([reply.status, await reply.text()], [404, "Not found"], path);
  }
});

test("signing in returns to the page asked for, with its own address, title and no broken rule", async () => {
  const browser = await openPages(false);
  const { page } = browser;
  const warnings: string[] = [];
  page.on("console", (message) => { if (message.type() === "error") warnings.push(message.text()); });
  try {
    await page.goto(GATEWAY + PagePath.Settings);
    await page.getByRole("button", { name: "Sign in with the test account" }).click();
    await page.waitForURL(GATEWAY + PagePath.Settings);
    await page.getByRole("heading", { level: 1, name: "Settings" }).waitFor();
    assert.match(await page.title(), /^Settings/);
    assert.deepEqual([browser.problems, warnings], [[], []]);
  } finally { await browser.close(); }
});

test("an ended session sends the owner to sign in, and back to the page they were on", async () => {
  const browser = await openPages(true);
  const { page } = browser;
  try {
    await page.goto(GATEWAY + PagePath.Agents);
    await page.getByRole("heading", { level: 1, name: "Agents" }).waitFor();
    await browser.endSession();
    await page.waitForTimeout(3_100);
    await page.evaluate(() => window.dispatchEvent(new Event("focus")));
    await page.waitForURL(`${GATEWAY}/signin?next=%2Fagents`);
  } finally { await browser.close(); }
});
