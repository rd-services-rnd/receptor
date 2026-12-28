import { test } from "node:test";
import assert from "node:assert/strict";
import { toClockText, toDateClockPhrase, toDateClockText, toFullText, toFutureText, toPastPhrase, toPastText, toResetText } from "../../client/src/time/time-text.ts";

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;
const NOW = Date.UTC(2026, 11, 22, 3, 41);
const MELBOURNE = { timeZone: "Australia/Melbourne" };
const LOS_ANGELES = { timeZone: "America/Los_Angeles" };

test("a time in the last week reads as how long ago, and an older one as its date", () => {
  const ages: [number, string][] = [
    [0, "Just now"], [-5_000, "Just now"], [44_000, "Just now"], [50_000, "1 min ago"], [59 * MINUTE, "59 min ago"], [HOUR, "1 h ago"], [23 * HOUR, "23 h ago"],
    [DAY, "1 day ago"], [6 * DAY + 23 * HOUR, "6 days ago"], [7 * DAY, "15 Dec"], [400 * DAY, "17 Nov 2025"],
  ];
  for (const [age, text] of ages) assert.equal(toPastText(NOW - age, NOW, MELBOURNE), text, String(age));
});

test("a time inside a sentence doesn't start with a capital, unless it is a month", () => {
  assert.equal(toPastPhrase(NOW, NOW, MELBOURNE), "just now");
  assert.equal(toPastPhrase(NOW - 30 * DAY, NOW, MELBOURNE), "22 Nov");
});

test("a time to come is never said to be zero away", () => {
  assert.deepEqual([0, 10_000, 90 * MINUTE, 29 * DAY].map((left) => toFutureText(NOW + left, NOW)), ["in 1 min", "in 1 min", "in 2 h", "in 29 days"]);
});

test("a limit's reset is shown in the viewer's own time zone", () => {
  const reset = Date.UTC(2026, 11, 23);
  assert.equal(toResetText(reset, NOW, MELBOURNE), "Resets at 11:00, in 20 h");
  assert.equal(toResetText(reset, NOW, LOS_ANGELES), "Resets at 16:00, in 20 h");
  assert.equal(toResetText(Date.UTC(2027, 0, 1), NOW, MELBOURNE), "Resets on 1 Jan 2027, in 10 days");
});

test("the full time names the day, the seconds and the zone", () => {
  assert.match(toFullText(NOW, MELBOURNE), /^Tuesday,? 22 December 2026\b.* 14:41:00 (?:GMT\+11|AEDT)$/);
});

test("a day is the viewer's day, not the relay's", () => {
  const lateUtc = Date.UTC(2026, 11, 21, 14, 30);
  assert.equal(toDateClockText(lateUtc, NOW, MELBOURNE), "Today 01:30");
  assert.equal(toDateClockText(lateUtc, NOW, LOS_ANGELES), "Today 06:30");
  assert.equal(toDateClockText(lateUtc, NOW, { timeZone: "UTC" }), "21 Dec 14:30");
  assert.equal(toClockText(Date.UTC(2026, 11, 21, 13, 0), MELBOURNE), "00:00");
});

test("a day and time inside a sentence keep today in lower case", () => {
  const lateUtc = Date.UTC(2026, 11, 21, 14, 30);
  assert.equal(toDateClockPhrase(lateUtc, NOW, MELBOURNE), "today 01:30");
  assert.equal(toDateClockPhrase(lateUtc, NOW, { timeZone: "UTC" }), "21 Dec 14:30");
});
