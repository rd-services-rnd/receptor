import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Page } from "playwright-core";
import { CLAUDE, AGENT_CALLBACK, GATEWAY } from "./support/hosts.ts";
import { RelayWorld, type TestOwner } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";

const MINUTE_MS = 60_000;
const isBackInApp = (url: URL) => url.href.startsWith(AGENT_CALLBACK) && url.searchParams.has("code");
const AXE = await readFile(createRequire(import.meta.url).resolve("axe-core/axe.min.js"), "utf8");

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

async function open(names = ["Pixel"], setup: Parameters<TestOwner["openBrowser"]>[0] = {}, redirect?: string) {
  const owner = world.createOwner();
  const phones: ScriptedPhone[] = [];
  for (const name of names) phones.push(await owner.addPhone(name));
  const agent = owner.createAgent(CLAUDE, redirect);
  const browser = await owner.openBrowser(setup);
  await browser.page.goto(GATEWAY + agent.buildAuthorizePath());
  return { owner, phones, agent, browser, page: browser.page };
}

async function choose(page: Page, names: string[]): Promise<void> {
  for (const box of await page.getByRole("checkbox").all()) if (await box.isEnabled()) await box.uncheck();
  for (const name of names) await page.getByRole("checkbox", { name }).check();
  await page.getByRole("button", { name: "Continue" }).click();
}

for (const answersInJson of [false, true]) {
  test(`the owner chooses two phones, approves on each and lands back in the app${answersInJson ? ", with phones that answer in JSON" : ""}`, async () => {
    const { phones, agent, browser, page } = await open(["Pixel", "Tablet"]);
    try {
      for (const phone of phones) Object.assign(phone, { approval: "wait", answersInJson });
      assert.equal(await page.getByRole("button", { name: "Continue" }).isEnabled(), false);
      await choose(page, ["Pixel", "Tablet"]);
      await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
      await page.getByText("42").waitFor();
      phones[0].approval = "approve";
      await page.getByRole("heading", { name: "Approve on Tablet" }).waitFor();
      assert.match(await page.locator(".places").innerText(), /Pixel\s+Approved\s+Tablet\s+Waiting/);
      phones[1].approval = "approve";
      await page.waitForURL(isBackInApp);
      const tokens = await agent.redeem(new URL(page.url()).searchParams.get("code")!);
      assert.equal((await agent.call(tokens, "tablet")).status, 200);
      assert.deepEqual(browser.problems, []);
    } finally { await browser.close(); }
  });
}

test("a declined phone can be asked again or left out", async () => {
  const { phones: [pixel, tablet], browser, page } = await open(["Pixel", "Tablet"]);
  try {
    tablet.approval = "decline";
    await choose(page, ["Pixel", "Tablet"]);
    await page.getByRole("heading", { name: "Couldn't connect Tablet" }).waitFor();
    await page.getByText("Request declined on Tablet.").waitFor();
    await page.getByRole("button", { name: "Try again" }).click();
    await page.getByText("Request declined on Tablet.").waitFor();
    await page.getByRole("button", { name: "Finish with 1 phone" }).click();
    await page.waitForURL(isBackInApp);
    assert.equal(pixel.connections.length, 1);
    assert.equal(tablet.connections.length, 0);
  } finally { await browser.close(); }
});

test("a silent phone says to open Receptor instead of an error page", async () => {
  const { phones: [phone], browser, page } = await open();
  try {
    phone.isSilent = true;
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByText("Open Receptor on Pixel.").waitFor({ timeout: 20_000 });
    phone.isSilent = false;
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForURL(isBackInApp);
  } finally { await browser.close(); }
});

test("a phone that reconnects while the owner answers keeps the same request", async () => {
  const { phones: [phone], browser, page } = await open();
  try {
    phone.approval = "wait";
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    await phone.goOffline();
    await page.getByText("Open Receptor on Pixel.").waitFor();
    await phone.goOnline();
    await page.getByText("Open Receptor on Pixel.").waitFor({ state: "hidden" });
    phone.approval = "approve";
    await page.waitForURL(isBackInApp);
    assert.equal(phone.requests.filter(({ path }) => path.startsWith("/authorize?")).length, 1);
  } finally { await browser.close(); }
});

test("a request nobody answers expires on the page and can be sent again", async () => {
  const { phones: [phone], browser, page } = await open();
  try {
    phone.approval = "wait";
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    await world.skipTime(4 * MINUTE_MS);
    await page.getByText("Request expired. Try again.").waitFor();
    phone.approval = "approve";
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForURL(isBackInApp);
  } finally { await browser.close(); }
});

test("two tabs on one sign-in connect the app once", async () => {
  const { owner, phones: [phone], browser, page } = await open();
  try {
    phone.approval = "wait";
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    const tab = await browser.openTab();
    await tab.goto(page.url());
    await tab.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    phone.approval = "approve";
    await Promise.any([page, tab].map((each) => each.waitForURL(isBackInApp)));
    await Promise.any([page, tab].map((each) => each.getByRole("heading", { name: "This sign-in has ended" }).waitFor()));
    assert.equal(phone.connections.length, 1);
    assert.equal((await (await owner.get("/api/overview")).json() as { agents: unknown[] }).agents.length, 1);
  } finally { await browser.close(); }
});

test("a relay session that ends during approval goes through sign-in, then carries on", async () => {
  const { phones: [phone], browser, page } = await open();
  try {
    phone.approval = "wait";
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    await Promise.all([page.waitForURL(/\/signin\?next=/), browser.endSession()]);
    await page.waitForURL(/\/authorize\/wait/);
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    phone.approval = "approve";
    await page.waitForURL(isBackInApp);
  } finally { await browser.close(); }
});

test("an approval given while the browser has no network is kept until the page comes back", async () => {
  const { phones: [phone], agent, browser, page } = await open();
  try {
    phone.approval = "wait";
    await page.addInitScript(() => {
      const send = window.fetch;
      window.fetch = async (...request: Parameters<typeof fetch>) => {
        const reply = await (await send(...request)).json() as { kind: string };
        document.documentElement.dataset.lost = reply.kind;
        throw new TypeError("the network went away");
      };
      document.addEventListener("visibilitychange", () => { window.fetch = send; }, { once: true, capture: true });
    });
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    phone.approval = "approve";
    await page.locator("html[data-lost=moved]").waitFor();
    await page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));
    await page.waitForURL(isBackInApp);
    assert.equal((await agent.call(await agent.redeem(new URL(page.url()).searchParams.get("code")!), "pixel")).status, 200);
  } finally { await browser.close(); }
});

test("an old number is gone when a page comes back after its request ran out", async () => {
  const { phones: [phone], browser, page } = await open();
  try {
    phone.approval = "wait";
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByText("42").waitFor();
    await page.route("**/api/approval/check", (route) => route.abort("internetdisconnected"));
    await page.waitForEvent("requestfailed");
    await page.evaluate((ms) => {
      const now = Date.now;
      Date.now = () => now() + ms;
      document.dispatchEvent(new Event("visibilitychange"));
    }, 4 * MINUTE_MS);
    assert.equal(await page.getByText("42").isVisible(), false);
    assert.equal(await page.getByText("Expires in 0 s").isVisible(), true);
  } finally { await browser.close(); }
});

test("an app that opens through its own kind of address leaves a page that says Approved, with a way back", async () => {
  const redirect = "cursor://anysphere.cursor-mcp/oauth/callback";
  const { phones: [phone], agent, browser, page } = await open(["Pixel"], {}, redirect);
  try {
    phone.approval = "wait";
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    phone.approval = "approve";
    await page.getByRole("heading", { name: "Approved" }).waitFor();
    assert.equal(await page.title(), "Approved · Receptor");
    assert.equal(await page.getByText("Expires in").count(), 0);
    const back = new URL(await page.getByRole("link", { name: "Go back" }).getAttribute("href") ?? "");
    assert.equal(back.href.startsWith(redirect), true);
    assert.equal((await agent.call(await agent.redeem(back.searchParams.get("code")!), "pixel")).status, 200);
  } finally { await browser.close(); }
});

test("without its script the page still finishes, with a button", async () => {
  const { phones: [phone], browser, page } = await open();
  try {
    await page.route("**/assets/approval-*", (route) => route.abort());
    phone.approval = "wait";
    await page.reload();
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("button", { name: "Check again" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    phone.approval = "approve";
    await page.getByRole("button", { name: "Check again" }).click();
    await page.getByRole("link", { name: "Go back" }).click();
    await page.waitForURL(isBackInApp);
  } finally { await browser.close(); }
});

test("a phone is added to an agent from the dashboard, and cancelling adds nothing", async () => {
  const { owner, phones: [, tablet], agent, browser, page } = await open(["Pixel", "Tablet"]);
  try {
    await choose(page, ["Pixel"]);
    await page.waitForURL(isBackInApp);
    await agent.redeem(new URL(page.url()).searchParams.get("code")!);
    const { agents: [{ id }] } = await (await owner.get("/api/overview")).json() as { agents: { id: string }[] };
    tablet.approval = "wait";
    for (const isCancelled of [true, false]) {
      await page.goto(`${GATEWAY}/agents/${id}`);
      await page.getByRole("button", { name: "Add a phone" }).click();
      await page.getByRole("heading", { name: "Add a phone" }).waitFor();
      await choose(page, ["Tablet"]);
      await page.getByRole("heading", { name: "Approve on Tablet" }).waitFor();
      if (isCancelled) await page.getByRole("button", { name: "Cancel" }).click();
      else tablet.approval = "approve";
      await page.waitForURL(`${GATEWAY}/agents/${id}`);
      assert.equal(tablet.connections.length, isCancelled ? 0 : 1);
    }
    assert.deepEqual(browser.problems, []);
  } finally { await browser.close(); }
});

test("every approval page passes axe and fits a small phone", async () => {
  const { phones, browser, page } = await open(["Pixel", "A phone with quite a long name in the hall"], { width: 360, height: 740 });
  const check = async (heading: string) => {
    await page.getByRole("heading", { name: heading }).waitFor();
    const { violations } = await page.evaluate(`${AXE};axe.run()`) as { violations: { id: string }[] };
    assert.deepEqual(violations.map(({ id }) => id), [], heading);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true, heading);
  };
  try {
    await check("Choose phones");
    phones[0].approval = "wait";
    await choose(page, ["Pixel", "A phone"]);
    await check("Approve on Pixel");
    phones[1].approval = "decline";
    phones[0].approval = "approve";
    await check("Couldn't connect A phone with quite a long name in the hall");
    await page.goto(`${GATEWAY}/authorize/wait?device_set=${"0".repeat(32)}`);
    await check("This sign-in has ended");
  } finally { await browser.close(); }
});

test("phone choices refresh without replacing ticks, focus or the disclosure", async () => {
  const { phones: [first, second], browser, page } = await open(["First", "Second"]);
  try {
    const box = page.getByRole("checkbox", { name: "First" });
    await box.check();
    await box.focus();
    await second.goOffline();
    await page.getByText("More phones").waitFor({ timeout: 8000 });
    assert.equal(await box.isChecked(), true);
    assert.equal(await box.evaluate(input => document.activeElement === input), true);
    await page.getByText("More phones").click();
    await second.goOnline();
    await page.getByRole("checkbox", { name: "Second Connected" }).waitFor({ timeout: 8000 });
    assert.equal(await box.isChecked(), true);
    await first.goOffline();
    await page.getByText("More phones").waitFor({ timeout: 8000 });
    assert.equal(await page.locator("details").evaluate(element => element.hasAttribute("open")), true);
  } finally { await browser.close(); }
});

test("a lone unavailable phone starts expanded and refresh respects a manual collapse", async () => {
  const { phones: [phone], browser, page } = await open();
  try {
    await phone.goOffline();
    await page.reload();
    const details = page.locator("details");
    const choice = page.getByRole("checkbox", { name: "Pixel" });
    assert.equal(await choice.isDisabled(), true);
    await page.getByText("More phones").click();
    const refresh = () => page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));
    const fetched = page.waitForResponse(response => response.url() === page.url());
    await refresh();
    await fetched;
    assert.equal(await details.evaluate(element => element.hasAttribute("open")), false);
    await phone.goOnline();
    await refresh();
    await choice.waitFor({ timeout: 8000 });
    assert.equal(await choice.isChecked(), true);
    assert.equal(await page.getByRole("button", { name: "Continue" }).isEnabled(), true);
    assert.equal(phone.requests.length, 0);
  } finally { await browser.close(); }
});

test("a refresh never adds another tick to the initial choice when the phones trade places", async () => {
  const { phones: [first, second], browser, page } = await open(["First", "Second"]);
  try {
    await second.goOffline();
    await page.reload();
    assert.equal(await page.getByRole("checkbox", { name: "First" }).isChecked(), true);
    await first.goOffline();
    await second.goOnline();
    await page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));
    const other = page.getByRole("checkbox", { name: "Second Connected" });
    await other.waitFor({ timeout: 8000 });
    assert.equal(await other.isChecked(), false);
    assert.equal(await page.getByRole("button", { name: "Continue" }).isEnabled(), false);
    await first.goOnline();
    const original = page.getByRole("checkbox", { name: "First Connected" });
    await original.waitFor({ timeout: 8000 });
    assert.equal(await original.isChecked(), true);
  } finally { await browser.close(); }
});
