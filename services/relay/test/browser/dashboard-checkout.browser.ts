import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Browser } from "playwright-core";
import { ApiPath, type PlansReply } from "../../src/api/owner-api.ts";
import { type DashboardSetup, launchBrowser, onDashboard, reply } from "./support/dashboard-world.ts";
import { buildOverview, buildUsage, PLANS } from "./support/owner-api-fixtures.ts";

const SCRIPT_URL = "https://cdn.example.test/paddle.js";
const CUSTOM_DATA = { account: "account-1", signature: "signature-1" };
const FAKE_PADDLE = `
window.paddleCalls = [];
window.Paddle = {
  Environment: { set: (environment) => paddleCalls.push(["environment", environment]) },
  Initialize: ({ token, eventCallback }) => { paddleCalls.push(["token", token]); window.tellPage = eventCallback; },
  Checkout: { open: ({ items, customData }) => paddleCalls.push(["open", items, customData]) },
};`;

const OPEN_PLANS: PlansReply = {
  ...PLANS,
  checkout: { scriptUrl: SCRIPT_URL, environment: "sandbox", clientToken: "test_token", customData: CUSTOM_DATA },
  offers: PLANS.offers.map((offer) => ({ ...offer, prices: offer.prices.map((price) => ({ ...price, priceId: `${offer.tier}-${price.interval}` })) })),
};
const CHECKOUT: DashboardSetup = {
  path: "/plan", outsideScripts: { [SCRIPT_URL]: FAKE_PADDLE }, answers: { [ApiPath.Plans]: reply(OPEN_PLANS) },
  checkoutSources: { scriptSrc: [new URL(SCRIPT_URL).origin], connectSrc: [], frameSrc: [] },
};

interface PaddleWindow { paddleCalls: unknown[]; tellPage: (event: { name: string }) => void }

let browser: Browser;
before(async () => { browser = await launchBrowser(); });
after(() => browser.close());

test("choosing a plan opens the checkout for that plan and period, tied to this account", () => onDashboard(browser, CHECKOUT, async ({ page, problems }) => {
  await page.getByRole("button", { name: "Yearly" }).click();
  await page.getByRole("button", { name: "Choose Plus" }).click();
  assert.deepEqual(await page.evaluate(() => (window as unknown as PaddleWindow).paddleCalls), [
    ["environment", "sandbox"], ["token", "test_token"], ["open", [{ priceId: "plus-yearly", quantity: 1 }], CUSTOM_DATA],
  ]);
  assert.equal(await page.getByText(/^Payment received/).count(), 0);
  await page.evaluate(() => (window as unknown as PaddleWindow).tellPage({ name: "checkout.completed" }));
  await page.getByText("Payment received. Your plan changes here once Paddle confirms it.").waitFor();
  assert.deepEqual(problems, []);
}));

test("a checkout that can't load says so and offers nothing to press", () => onDashboard(browser, { ...CHECKOUT, outsideScripts: {} }, async ({ page }) => {
  await page.getByText("Checkout couldn't load. Reload the page.").waitFor();
  assert.deepEqual(await page.getByRole("button", { name: /^Choose/ }).evaluateAll((buttons) => buttons.map((button) => (button as HTMLButtonElement).disabled)), [true, true]);
}));

test("the checkout also works when the owner comes from another page of the dashboard", () => onDashboard(browser, { ...CHECKOUT, path: "/settings" }, async ({ page, problems }) => {
  await page.getByRole("link", { name: "Usage and plan" }).click();
  await page.getByRole("button", { name: "Choose Pro" }).click();
  assert.deepEqual((await page.evaluate(() => (window as unknown as PaddleWindow).paddleCalls)).at(-1), ["open", [{ priceId: "pro-monthly", quantity: 1 }], CUSTOM_DATA]);
  assert.deepEqual(problems, []);
}));

test("an owner who already pays is sent to Paddle to change or cancel, and can't buy a second plan", () => {
  const plans = { ...OPEN_PLANS, current: "plus", portalUrl: "https://portal.example.test/" };
  return onDashboard(browser, { ...CHECKOUT, overview: buildOverview({ usage: buildUsage({ planName: "Plus" }) }), answers: { [ApiPath.Plans]: reply(plans) } }, async ({ page }) => {
    assert.equal(await page.getByRole("link", { name: "Manage or cancel your subscription with Paddle" }).getAttribute("href"), plans.portalUrl);
    assert.equal(await page.getByRole("button", { name: /^Choose/ }).count(), 0);
    await page.getByText("Change it with Paddle").waitFor();
  });
});
