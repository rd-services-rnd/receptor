import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath } from "../../src/api/owner-api.ts";
import { CLERK, GATEWAY } from "./support/hosts.ts";
import { RelayWorld } from "./support/relay-world.ts";

const MINUTE_MS = 60_000;
const HOUR_MS = 60 * MINUTE_MS;
const SIGN_IN_ADDRESS = /\/signin\?next=/;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

test("signing in gives one relay session, and the dashboard never loads Clerk", async () => {
  const owner = world.createOwner();
  await owner.addPhone("Pixel");
  const browser = await owner.openBrowser({ isSignedIn: false });
  try {
    await browser.page.goto(GATEWAY);
    await browser.page.getByRole("button", { name: "Sign in with the test account" }).click();
    await browser.page.waitForURL(`${GATEWAY}/`);
    const cookie = await browser.findCookie("__Host-receptor");
    assert.equal(cookie?.httpOnly && cookie.secure && cookie.sameSite === "Lax", true);
    const clerkRequests: string[] = [];
    browser.page.on("request", (request) => { if (request.url().startsWith(CLERK)) clerkRequests.push(request.url()); });
    await browser.page.reload({ waitUntil: "networkidle" });
    await browser.page.getByRole("navigation", { name: "Dashboard" }).waitFor();
    assert.deepEqual(clerkRequests, []);
    assert.deepEqual(browser.problems, []);
  } finally { await browser.close(); }
});

test("a session outlives Clerk's one-minute token and ends after 12 hours", async () => {
  const owner = world.createOwner();
  const cookie = owner.cookie;
  await owner.addPhone("Pixel");
  const read = () => world.fetch(`${GATEWAY}/api/overview`, { headers: { Cookie: cookie } });
  await world.skipTime(11 * HOUR_MS);
  assert.equal((await read()).status, 200);
  await world.skipTime(HOUR_MS + MINUTE_MS);
  assert.equal((await read()).status, 401);
});

const UNREADABLE_SESSION = `${Date.now() + HOUR_MS}.${"a".repeat(32)}.${"b".repeat(64)}`;

test("an owner whose browser has a session the relay can't read is signed in again by itself, on the page they asked for", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const [name, value] = owner.clerkCookie.split("=");
  const pages = [["/", "/"], ["/?delete-account=1", "/delete-account"], ["/devices", "/agents"], [`/phones/${phone.id}/activity`, `/phones/${phone.id}/activity`]];
  for (const [asked, shown] of pages) {
    const browser = await owner.openBrowser();
    try {
      await browser.endSession();
      await browser.context.addCookies([{ name, value }, { name: "__Host-receptor", value: UNREADABLE_SESSION }].map((cookie) => ({ ...cookie, url: GATEWAY, secure: true })));
      await browser.page.goto(GATEWAY + asked);
      await browser.page.waitForURL(GATEWAY + shown);
      assert.equal((await browser.findCookie("__Host-receptor"))?.value.startsWith("2."), true, asked);
      assert.deepEqual(browser.problems, [], asked);
    } finally { await browser.close(); }
  }
});

test("signing out ends the relay session and the Clerk session", async () => {
  const owner = world.createOwner();
  const browser = await owner.openBrowser();
  try {
    await browser.page.goto(GATEWAY, { waitUntil: "networkidle" });
    await browser.page.getByRole("button", { name: "Sign out" }).click();
    await browser.page.waitForURL(SIGN_IN_ADDRESS);
    await browser.page.getByRole("button", { name: "Sign in with the test account" }).waitFor();
    assert.equal(await browser.findCookie("__Host-receptor"), undefined);
    await browser.page.goto(GATEWAY);
    await browser.page.getByRole("button", { name: "Sign in with the test account" }).waitFor();
  } finally { await browser.close(); }
});

test("a phone's link page can change the account it will be linked to", async () => {
  const owner = world.createOwner();
  const browser = await owner.openBrowser();
  const page = `${GATEWAY}/enrol?challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&joinsAgents=true`;
  try {
    await browser.page.goto(page);
    await browser.page.getByRole("button", { name: "Use a different account" }).click();
    await browser.page.getByRole("button", { name: "Sign in with the test account" }).waitFor();
    assert.equal(await browser.findCookie("__Host-receptor"), undefined);
    await browser.page.getByRole("button", { name: "Sign in with the test account" }).click();
    await browser.page.waitForURL(page);
    await browser.page.getByRole("heading", { name: "Link this phone" }).waitFor();
  } finally { await browser.close(); }
});

test("deleting the account needs the button, then signs out", async () => {
  const owner = world.createOwner();
  const browser = await owner.openBrowser();
  try {
    await browser.page.goto(`${GATEWAY}/?delete-account=1`);
    await browser.page.waitForURL(`${GATEWAY}/delete-account`);
    assert.equal(browser.isAccountDeleted, false);
    await browser.page.getByRole("button", { name: "Delete account" }).click();
    await browser.page.getByRole("heading", { name: "Account deleted" }).waitFor();
    assert.equal(browser.isAccountDeleted, true);
    assert.deepEqual(browser.posts.filter(({ path }) => path === ApiPath.RevokeAppleSignIn).map(({ status }) => status), [200]);
    assert.equal(await browser.findCookie("__Host-receptor"), undefined);
  } finally { await browser.close(); }
});

test("signing in, out and straight back asks for a sign-in, not an error page", async () => {
  const owner = world.createOwner();
  const browser = await owner.openBrowser({ isSignedIn: false });
  try {
    await browser.page.goto(GATEWAY);
    await browser.page.getByRole("button", { name: "Sign in with the test account" }).click();
    await browser.page.waitForURL(`${GATEWAY}/`);
    assert.equal(await browser.page.evaluate(async () => (await fetch("/signout", { method: "POST" })).status), 204);
    const nextVisit = await browser.openTab();
    await nextVisit.goto(GATEWAY);
    assert.match(nextVisit.url(), SIGN_IN_ADDRESS);
    assert.doesNotMatch(await nextVisit.locator("body").innerText(), /didn't finish/);
  } finally { await browser.close(); }
});
