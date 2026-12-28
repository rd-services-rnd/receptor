import { test } from "node:test";
import assert from "node:assert/strict";
import { parsePageRoute } from "../../client/src/app/page-route.ts";
import { toCounted, toListText } from "../../client/src/controls/plain-list.ts";
import { toVisible } from "../../client/src/controls/visible-text.ts";
import { listNewestFirst, toHistoryLine } from "../../client/src/history/history-text.ts";
import { isWholeLinkCode, toLinkRefusalText, toTidyLinkCode } from "../../client/src/linking/link-code-text.ts";
import { findLimitNotice, toCallsMeter, toDataMeter, toGigabytes } from "../../client/src/usage/usage-text.ts";
import { LinkRefusal, PhoneTab, toAgentPath, toPhonePath } from "../../src/api/owner-api.ts";
import { buildUsage, HISTORY, NOW_MS } from "../browser/support/owner-api-fixtures.ts";

const UTC = { timeZone: "UTC" };

test("each page has its own address, and any other address is a missing page", () => {
  assert.deepEqual(parsePageRoute("/"), { kind: "phones" });
  assert.deepEqual(parsePageRoute("/agents/"), { kind: "agents", agentId: null });
  assert.deepEqual(parsePageRoute(toAgentPath("3f9a")), { kind: "agents", agentId: "3f9a" });
  assert.deepEqual(parsePageRoute("/phones/a1b2"), { kind: "phone", phoneId: "a1b2", tab: PhoneTab.Agents });
  for (const tab of Object.values(PhoneTab)) assert.deepEqual(parsePageRoute(toPhonePath("a1b2", tab)), { kind: "phone", phoneId: "a1b2", tab });
  for (const path of ["/phones", "/phones/a/b", "/phones/a/activity/b", "/agents/a/b", "/toString", "/constructor", "//", "/plan/x"]) assert.deepEqual(parsePageRoute(path), { kind: "missing" }, path);
});

test("a link code is tidied however it was typed or pasted", () => {
  for (const typed of ["k7qm2x9prw4t", " K7QM-2X9P-RW4T ", "k7qm 2x9p rw4t", "k7qm—2x9p—rw4t", "K7QM2X9PRW4TEXTRA"]) {
    assert.equal(toTidyLinkCode(typed), "K7QM-2X9P-RW4T", typed);
  }
  assert.equal(toTidyLinkCode("k7qm2"), "K7QM-2");
  assert.equal(toTidyLinkCode(""), "");
  assert.deepEqual(["K7QM-2X9P-RW4T", "K7QM-2X9P-RW4"].map(isWholeLinkCode), [true, false]);
});

test("every reason a code didn't work says what to do next", () => {
  for (const reason of Object.values(LinkRefusal)) assert.match(toLinkRefusalText(reason, 10), /[Gg]et a new|Replace one/, reason);
  assert.match(toLinkRefusalText(LinkRefusal.AccountFull, 10), /up to 10 phones/);
});

test("data is rounded down, so a limit never looks reached early, and a little never looks like none", () => {
  assert.deepEqual([0, 1, 10_000_000, 412_000_000, 999_999_999, 5_000_000_000].map(toGigabytes), ["0", "<0.01", "0.01", "0.41", "0.99", "5"]);
});

test("usage shows its limit, or says there is none", () => {
  assert.deepEqual([toCallsMeter(buildUsage()).usedText, toCallsMeter(buildUsage()).limitText], ["312", "of 500"]);
  assert.deepEqual([toDataMeter(buildUsage()).usedText, toDataMeter(buildUsage()).limitText], ["0.41 GB", "of 1 GB"]);
  assert.deepEqual([toCallsMeter(buildUsage({ limits: null })).limitText, toDataMeter(buildUsage({ limits: null })).limitText], ["No daily limit", "No monthly limit"]);
});

test("a reached limit says which one and until when, and the month's comes first", () => {
  const find = (changes: object) => findLimitNotice({ usage: buildUsage(changes) }, NOW_MS, UTC);
  assert.equal(find({}), null);
  assert.equal(find({ limits: null, callsToday: 1_000_000 }), null);
  assert.deepEqual(find({ callsToday: 500 }), { title: "Today's calls are used up", text: "Agents can't use your phones until 00:00 tomorrow." });
  assert.equal(findLimitNotice({ usage: buildUsage({ callsToday: 500 }) }, NOW_MS, { timeZone: "America/Los_Angeles" })?.text, "Agents can't use your phones until 16:00 tomorrow.");
  assert.deepEqual(find({ callsToday: 500, bytesThisMonth: 1_000_000_000 }), { title: "This month's data is used up", text: "Agents can't use your phones until 1 Jan 2027, 00:00." });
});

test("connection history is newest first in plain words, without records this page doesn't know", () => {
  const unknown = [{ ...HISTORY.records[0], end: "later_kind" }] as unknown as typeof HISTORY.records;
  assert.deepEqual(listNewestFirst([...HISTORY.records, ...unknown]).map(toHistoryLine), [
    { what: "Slow answer", purpose: "Agent request", lasted: "20 to 60 seconds" },
    { what: "Phone disconnected", purpose: "File link", lasted: "Under 1 second" },
    { what: "Phone disconnected", purpose: "Phone's connection", lasted: "1 to 24 hours" },
    { what: "Disconnected, phone not responding", purpose: "Phone's connection", lasted: "1 to 24 hours" },
    { what: "No answer in time", purpose: "Agent request", lasted: "1 to 5 minutes" },
  ]);
});

test("lists and counts read as a sentence would say them", () => {
  assert.deepEqual([[], ["A"], ["A", "B"], ["A", "B", "C"]].map((names) => toListText(names, "and")), ["", "A", "A and B", "A, B and C"]);
  assert.deepEqual([toCounted(1, "agent"), toCounted(1_200, "agent")], ["1 agent", "1,200 agents"]);
});

test("characters that hide or reorder text are shown by number, and new lines and other alphabets are kept", () => {
  assert.equal(toVisible("a\u202Eb\u200Bc\u0007"), "a[U+202E]b[U+200B]c[U+0007]");
  assert.equal(toVisible("Mum's फ़ोन 📱\nline"), "Mum's फ़ोन 📱\nline");
});
