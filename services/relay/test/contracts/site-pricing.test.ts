import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { experimental_readRawConfig } from "wrangler";
import { BillingInterval, PRICE_TEXT, TIER_NAMES } from "../../src/hosted/plans.ts";
import { BYTES_PER_GB } from "../../src/usage/limits.ts";
import { PAID_TIERS, parsePaidLimits } from "../../src/usage/tier.ts";

const PRICING_PAGE = readFileSync(new URL("../../../../site/src/pages/pricing.html", import.meta.url), "utf8");
const { rawConfig } = experimental_readRawConfig({ config: new URL("../../wrangler.production.toml", import.meta.url).pathname });
const DEPLOYED = { ...rawConfig.vars } as Record<string, string>;
const COUNT = new Intl.NumberFormat("en-GB");
const AMOUNT = /US\$[0-9.]+/;

function listRow(heading: string): string[] {
  const row = new RegExp(`<tr><th scope="row">${heading}</th>(.*?)</tr>`).exec(PRICING_PAGE);
  assert.ok(row, heading);
  return [...row[1].matchAll(/<td>(.*?)<\/td>/g)].map((cell) => cell[1]);
}

test("the marketing pricing page names each paid plan with the relay's prices and deployed limits, in the same column", () => {
  const columns = [...PRICING_PAGE.matchAll(/<th scope="col">([^<]+)/g)].map((column) => column[1]);
  const monthly = listRow("Monthly price");
  const yearly = listRow("Yearly price");
  const requests = listRow("Requests per day");
  const data = listRow("Data per month");
  for (const tier of PAID_TIERS) {
    const column = columns.indexOf(TIER_NAMES[tier]);
    assert.ok(column > 0, tier);
    const limits = parsePaidLimits(tier, DEPLOYED);
    assert.equal(limits.kind, "set", tier);
    if (limits.kind !== "set") continue;
    assert.equal(monthly[column], AMOUNT.exec(PRICE_TEXT[tier][BillingInterval.Monthly])![0], tier);
    assert.equal(yearly[column], AMOUNT.exec(PRICE_TEXT[tier][BillingInterval.Yearly])![0], tier);
    assert.equal(requests[column], COUNT.format(limits.limits.requestsPerDay), tier);
    assert.equal(data[column], `${COUNT.format(limits.limits.bytesPerMonth / BYTES_PER_GB)} GB`, tier);
  }
});
