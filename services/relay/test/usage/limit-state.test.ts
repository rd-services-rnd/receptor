import { test } from "node:test";
import assert from "node:assert/strict";
import { FAIR_USE, FILE_LINK_REQUESTS_PER_DAY, toFileLinkLimitState, toLimitState, toMonthlyLimitState } from "../../src/usage/limits.ts";
import { buildOverLimitText, OverLimit, toWaitWords } from "../../src/gateway/retry-reply.ts";

const at = Date.UTC(2026, 10, 16, 23, 0, 0);
const within = { requests: 10, bytes: 1_000, durationMs: 5 };

test("the free fair-use limits are 500 requests a day and 1 GB a month", () => {
  assert.equal(FAIR_USE.requestsPerDay, 500);
  assert.equal(FAIR_USE.bytesPerMonth, 1_000_000_000);
});

test("usage under both limits is let through", () => {
  assert.deepEqual(toLimitState(within, within, at, FAIR_USE), { kind: "within" });
  assert.deepEqual(toLimitState({ ...within, requests: FAIR_USE.requestsPerDay - 1 }, within, at, FAIR_USE), { kind: "within" });
});

test("the daily request limit holds until the next UTC midnight", () => {
  assert.deepEqual(toLimitState({ ...within, requests: FAIR_USE.requestsPerDay }, within, at, FAIR_USE), {
    kind: "over", limit: "requests-per-day", used: FAIR_USE.requestsPerDay, allowed: FAIR_USE.requestsPerDay, retryAfterSeconds: 3_600, period: "2026-11-16",
  });
});

test("the monthly data limit holds until the first of next month, and wins over the daily one", () => {
  const hit = toLimitState({ ...within, requests: FAIR_USE.requestsPerDay }, { ...within, bytes: FAIR_USE.bytesPerMonth }, at, FAIR_USE);
  assert.deepEqual(hit, {
    kind: "over", limit: "bytes-per-month", used: FAIR_USE.bytesPerMonth, allowed: FAIR_USE.bytesPerMonth, retryAfterSeconds: 14 * 86_400 + 3_600, period: "2026-11",
  });
});

test("the daily file-link limit is 500 and holds until the next UTC midnight", () => {
  assert.equal(FILE_LINK_REQUESTS_PER_DAY, 500);
  assert.deepEqual(toFileLinkLimitState(0, at), { kind: "within" });
  assert.deepEqual(toFileLinkLimitState(499, at), { kind: "within" });
  assert.deepEqual(toFileLinkLimitState(500, at), { kind: "over", retryAfterSeconds: 3_600 });
});

test("the monthly data limit alone holds until the first of next month, whatever the day's requests", () => {
  assert.deepEqual(toMonthlyLimitState(within, at, FAIR_USE), { kind: "within" });
  assert.deepEqual(toMonthlyLimitState({ ...within, bytes: FAIR_USE.bytesPerMonth }, at, FAIR_USE), {
    kind: "over", limit: "bytes-per-month", used: FAIR_USE.bytesPerMonth, allowed: FAIR_USE.bytesPerMonth, retryAfterSeconds: 14 * 86_400 + 3_600, period: "2026-11",
  });
});

test("the wait before a limit resets is said in minutes, hours or days, rounded the way a person would say it", () => {
  const cases: [number, string][] = [
    [1, "in a minute"], [60, "in a minute"], [61, "in 2 minutes"], [59 * 60, "in 59 minutes"], [59 * 60 + 1, "in about an hour"],
    [90 * 60 - 1, "in about an hour"], [90 * 60, "in about 2 hours"], [47 * 3600, "in about 47 hours"], [48 * 3600, "in about 2 days"], [21 * 86400 + 9 * 3600, "in about 21 days"],
  ];
  assert.deepEqual(cases.map(([seconds]) => toWaitWords(seconds)), cases.map(([, words]) => words));
});

test("an over-limit answer says when to try again from the real reset: the next UTC midnight for a day's requests, the next UTC month for data", () => {
  const nowMs = Date.UTC(2026, 11, 10, 19, 0, 0);
  const overDay = toLimitState({ requests: FAIR_USE.requestsPerDay, bytes: 0, durationMs: 0 }, { requests: 0, bytes: 0, durationMs: 0 }, nowMs, FAIR_USE);
  const overMonth = toMonthlyLimitState({ requests: 0, bytes: FAIR_USE.bytesPerMonth, durationMs: 0 }, nowMs, FAIR_USE);
  const overFileLinks = toFileLinkLimitState(FILE_LINK_REQUESTS_PER_DAY, nowMs);
  assert.ok(overDay.kind === "over" && overMonth.kind === "over" && overFileLinks.kind === "over");
  assert.equal(buildOverLimitText(OverLimit.UpgradableData, 4 * 86400), "Monthly data limit reached. Try again in about 4 days. More at receptor.sh/pricing");
  assert.equal(buildOverLimitText(OverLimit.Upgradable, overDay.retryAfterSeconds), "Daily limit reached. Try again in about 5 hours. More at receptor.sh/pricing");
  assert.equal(buildOverLimitText(OverLimit.TopPlanData, overMonth.retryAfterSeconds), "Monthly data limit reached. Try again in about 21 days.");
  assert.equal(buildOverLimitText(OverLimit.FileLinks, overFileLinks.retryAfterSeconds), "This Receptor account has reached today's limit for file links. Try again in about 5 hours.");
});
