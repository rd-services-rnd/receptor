import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Page } from "playwright-core";
import { escapeHtml } from "../../src/owner/owner-pages.ts";
import { AGENT_APP, AGENT_CALLBACK, CLAUDE, GATEWAY } from "./support/hosts.ts";
import { RelayWorld } from "./support/relay-world.ts";

const ANDROID = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Mobile Safari/537.36";
const COMPUTER = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36";
const OTHER_PAGE = "https://other.agent.localhost/done";
const OWN_FORMS = "form-action 'self'";
const WEB_FORMS = "form-action https:";

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

interface Start { redirect?: string; userAgent?: string; isTapped?: boolean; isSignedIn?: boolean }

async function begin({ redirect = AGENT_CALLBACK, userAgent = ANDROID, isTapped = true, isSignedIn = true }: Start = {}) {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const agent = owner.createAgent(CLAUDE, redirect);
  const browser = await owner.openBrowser({ width: 412, height: 860, userAgent, isSignedIn });
  const { page } = browser;
  const seen = { submits: [] as string[], policies: [] as string[], callbacks: [] as { url: URL; referer: string | undefined }[], console: [] as string[] };
  await browser.context.exposeBinding("noteSubmit", (_source, method: string) => { seen.submits.push(method); });
  await browser.context.addInitScript(() => addEventListener("submit", ({ target }) => {
    if (target instanceof HTMLFormElement && target.matches("[data-return]")) void (window as unknown as { noteSubmit(method: string): void }).noteSubmit(target.method);
  }));
  page.on("console", (message) => seen.console.push(message.text()));
  page.on("response", async (response) => {
    if (response.request().isNavigationRequest() && response.url().startsWith(`${GATEWAY}/authorize/wait`) && response.request().method() === "POST") seen.policies.push(response.headers()["content-security-policy"] ?? "");
  });
  page.on("request", async (request) => {
    if (request.isNavigationRequest() && request.url().startsWith(redirect)) seen.callbacks.push({ url: new URL(request.url()), referer: (await request.allHeaders()).referer });
  });
  const start = GATEWAY + agent.buildAuthorizePath();
  if (isTapped) {
    await page.goto(AGENT_APP);
    await page.setContent(`<a href="${escapeHtml(start)}">Connect</a>`);
    await page.getByRole("link", { name: "Connect" }).click();
  } else await page.goto(start);
  return { phone, agent, browser, page, seen };
}

async function approve(page: Page): Promise<void> {
  await page.getByRole("button", { name: "Continue" }).click();
}

const isBackAt = (redirect: string) => (url: URL) => url.href.startsWith(redirect) && url.searchParams.has("code");

for (const redirect of [AGENT_CALLBACK, `${AGENT_CALLBACK}?tenant=a+b%26c&empty=`]) {
  test(`a sign-in tapped on a web page in an Android browser goes back to ${redirect} by a form`, async () => {
    const { phone, agent, browser, page, seen } = await begin({ redirect });
    try {
      await approve(page);
      await page.waitForURL(isBackAt(AGENT_CALLBACK));
      const back = new URL(page.url());
      const code = back.searchParams.get("code") ?? "";
      const expected = new URL(redirect);
      for (const [name, value] of [["code", code], ["state", "agent-state"], ["iss", GATEWAY]]) expected.searchParams.set(name, value);
      assert.equal(back.href, expected.href);
      assert.deepEqual(seen.submits, ["get"]);
      assert.equal(seen.callbacks.length, 1);
      assert.equal(seen.callbacks[0].referer, undefined);
      assert.equal(seen.policies.at(-1)?.includes(WEB_FORMS), true);
      assert.deepEqual(seen.console, []);
      assert.deepEqual(browser.problems, []);
      assert.equal(phone.requests.some(({ path }) => path.includes("started_in")), false);
      assert.equal((await agent.call(await agent.redeem(code), "pixel")).status, 200);
    } finally { await browser.close(); }
  });
}

test("an app whose address sends the browser on to another site still finishes", async () => {
  const { agent, browser, page, seen } = await begin();
  try {
    await page.route(`${AGENT_CALLBACK}?*`, (route) => route.fulfill({ status: 302, headers: { location: OTHER_PAGE } }));
    await page.route(OTHER_PAGE, (route) => route.fulfill({ contentType: "text/html", body: "<h1>Connected</h1>" }));
    await approve(page);
    await page.waitForURL(OTHER_PAGE);
    assert.deepEqual(seen.submits, ["get"]);
    assert.equal((await agent.call(await agent.redeem(seen.callbacks[0].url.searchParams.get("code")!), "pixel")).status, 200);
  } finally { await browser.close(); }
});

test("a tap that has to sign in to Receptor first still goes back by a form", async () => {
  const { browser, page, seen } = await begin({ isSignedIn: false });
  try {
    await page.getByRole("button", { name: "Sign in with the test account" }).click();
    await approve(page);
    await page.waitForURL(isBackAt(AGENT_CALLBACK));
    assert.deepEqual(seen.submits, ["get"]);
  } finally { await browser.close(); }
});

test("without its script the way back is a button on the same form", async () => {
  const { phone, browser, page, seen } = await begin();
  try {
    await page.route("**/assets/approval-*", (route) => route.abort());
    phone.approval = "wait";
    await page.reload();
    await approve(page);
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    phone.approval = "approve";
    await page.getByRole("button", { name: "Check again" }).click();
    await page.getByRole("heading", { name: "Approved" }).waitFor();
    assert.equal(await page.title(), "Approved · Receptor");
    assert.equal(new URL(page.url()).searchParams.has("code"), false);
    await page.getByRole("button", { name: "Go back" }).click();
    await page.waitForURL(isBackAt(AGENT_CALLBACK));
    assert.deepEqual(seen.submits, ["get"]);
  } finally { await browser.close(); }
});

const UNCHANGED: [string, Start][] = [
  ["an app that opened the sign-in itself", { isTapped: false }],
  ["a computer", { userAgent: COMPUTER }],
  ["an address on this device", { redirect: "http://localhost:6274/callback" }],
  ["an address on this device by number", { redirect: "http://127.0.0.1:33418/callback" }],
];

for (const [who, start] of UNCHANGED) {
  test(`${who} still goes back by its link`, async () => {
    const { agent, browser, page, seen } = await begin(start);
    const redirect = start.redirect ?? AGENT_CALLBACK;
    try {
      if (start.redirect) await browser.context.route(`${new URL(redirect).origin}/**`, (route) => route.fulfill({ contentType: "text/html", body: "<h1>Connected</h1>" }));
      await approve(page);
      await page.waitForURL(isBackAt(redirect));
      assert.deepEqual(seen.submits, []);
      assert.equal(seen.callbacks[0].referer, undefined);
      assert.equal(seen.policies.at(-1)?.includes(OWN_FORMS), true);
      assert.deepEqual(seen.console, []);
      assert.equal((await agent.call(await agent.redeem(new URL(page.url()).searchParams.get("code")!), "pixel")).status, 200);
    } finally { await browser.close(); }
  });
}

test("an app with its own kind of address keeps its link when the sign-in was tapped on a web page", async () => {
  const redirect = "cursor://anysphere.cursor-mcp/oauth/callback";
  const { agent, browser, page, seen } = await begin({ redirect });
  try {
    await approve(page);
    const link = page.getByRole("link", { name: "Go back" });
    await link.waitFor();
    const back = new URL(await link.getAttribute("href") ?? "");
    assert.equal(back.href.startsWith(redirect), true);
    assert.deepEqual(seen.submits, []);
    assert.equal((await agent.call(await agent.redeem(back.searchParams.get("code")!), "pixel")).status, 200);
  } finally { await browser.close(); }
});
