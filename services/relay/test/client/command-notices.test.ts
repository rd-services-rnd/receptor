import { test } from "node:test";
import assert from "node:assert/strict";
import { toAgentCutOffNotice, toDirectCutOffNotice, toManyCutOffNotice, toPhoneCutOffNotice, toSignedOutNotice } from "../../client/src/commands/cut-off-result.ts";
import { AgentExit } from "../../client/src/agents/agent-exit.ts";
import { toFailedNotice, toReadFailureText } from "../../client/src/commands/failed-answer.ts";
import { toPauseEveryNotice, toPauseNotice } from "../../client/src/commands/pause-result.ts";
import { Tone } from "../../client/src/controls/tone.ts";
import { ApiError, PhoneResult } from "../../src/api/owner-api.ts";

const NAMES: Record<string, string> = { p: "Pixel 9", t: "Galaxy Tab S9", s: "Spare phone" };
const toPhoneName = (id: string) => NAMES[id];
const NOT_DONE = Object.values(PhoneResult).filter((result) => result !== PhoneResult.Done);

test("an agent that was cut off is said to be, whatever its phone answered", () => {
  for (const result of Object.values(PhoneResult)) {
    const notice = toAgentCutOffNotice({ isCutOff: true, phones: [{ phoneId: "p", result }] }, "Claude", ["Pixel 9"], toPhoneName);
    assert.deepEqual([notice.tone, notice.title], [Tone.Good, "Claude can't use Pixel 9 any more."], result);
    assert.equal(notice.lines.length, result === PhoneResult.Done ? 0 : 1, result);
    assert.doesNotMatch(notice.lines.join(), /failed|error|dropped it/i, result);
  }
});

test("what a phone still has to do is said in its own words", () => {
  const line = (result: PhoneResult) => toAgentCutOffNotice({ isCutOff: true, phones: [{ phoneId: "p", result }] }, "Claude", ["Pixel 9"], toPhoneName).lines[0];
  assert.equal(line(PhoneResult.Offline), "Pixel 9 will drop it when it's back online.");
  assert.equal(line(PhoneResult.NoAnswer), "Pixel 9 hasn't confirmed yet. Receptor keeps trying.");
  assert.equal(line(PhoneResult.NeedsUpdate), "Pixel 9 still lists it. Update Receptor on Pixel 9 to clear it from here.");
  assert.equal(line(PhoneResult.Refused), "Pixel 9 still lists it. Disconnect it in Receptor on the phone.");
});

test("signing out one sign-in says so, and what a phone it leaves still has to do", () => {
  const outcomes = [{ phoneId: "a", result: PhoneResult.Done }, { phoneId: "b", result: PhoneResult.Offline }];
  assert.deepEqual(toSignedOutNotice({ isCutOff: true, phones: outcomes }, "Claude", (id) => id === "b" ? "Tablet" : "Pixel"),
    { tone: Tone.Good, title: "Signed out one Claude sign-in.", lines: ["Tablet will drop Claude when it's back online."] });
});

test("disconnecting every agent of a phone names the phone and keeps the two results apart", () => {
  assert.deepEqual(toPhoneCutOffNotice(PhoneResult.Done, "Pixel 9"), { tone: Tone.Good, title: "No agent can use Pixel 9 any more.", lines: [] });
  assert.deepEqual(toPhoneCutOffNotice(PhoneResult.Offline, "Pixel 9"), {
    tone: Tone.Attention, title: "Agents that use your Receptor address can't use Pixel 9 any more.",
    lines: ["Pixel 9 will drop them when it's back online.", "Agents connected another way, such as over Tailscale, may still have access. Choose Disconnect every agent again when Pixel 9 is connected."],
  });
  for (const result of NOT_DONE) assert.match(toPhoneCutOffNotice(result, "Pixel 9").lines.join(" "), /another way.*may still have access/, result);
});

test("an agent only the phone knows is cut off only when the phone says so", () => {
  assert.equal(toDirectCutOffNotice(PhoneResult.Done, "Codex", "Pixel 9").title, "Codex can't use Pixel 9 any more.");
  assert.deepEqual(toDirectCutOffNotice(PhoneResult.Offline, "Codex", "Pixel 9"), { tone: Tone.Attention, title: "Pixel 9 hasn't disconnected Codex yet.", lines: ["It will when it's back online."] });
  for (const result of NOT_DONE) assert.match(toDirectCutOffNotice(result, "Codex", "Pixel 9").title, /hasn't disconnected Codex yet|Codex is still connected/, result);
});

test("a bulk disconnect gives one line for each phone, and names any agent that is still connected", () => {
  const cutOff = (agentId: string, results: Record<string, PhoneResult>) => ({ agentId, isFound: true, isCutOff: true, phones: Object.entries(results).map(([phoneId, result]) => ({ phoneId, result })) });
  const all = toManyCutOffNotice([cutOff("a", { p: PhoneResult.Done, t: PhoneResult.Offline }), cutOff("b", { t: PhoneResult.Offline })], (id) => `Agent ${id}`, toPhoneName);
  assert.deepEqual(all, { tone: Tone.Good, title: "2 agents can't use your phones any more.", lines: ["Galaxy Tab S9 will drop 2 of them when it's back online."] });
  const some = toManyCutOffNotice([cutOff("a", { p: PhoneResult.Done }), { agentId: "b", isFound: true, isCutOff: false, phones: [] }], (id) => `Agent ${id}`, toPhoneName);
  assert.deepEqual(some, { tone: Tone.Attention, title: "1 agent can't use your phones any more.", lines: ["Agent b is still connected. Try again."] });
  const none = toManyCutOffNotice([{ agentId: "a", isFound: true, isCutOff: false, phones: [] }, { agentId: "b", isFound: true, isCutOff: false, phones: [] }], (id) => `Agent ${id}`, toPhoneName);
  assert.deepEqual(none, { tone: Tone.Problem, title: "Nothing was disconnected.", lines: ["Agent a and Agent b are still connected. Try again."] });
});

test("an agent that was already gone is never said to be cut off or still connected", () => {
  const gone = (agentId: string) => ({ agentId, isFound: false, isCutOff: false, phones: [] });
  const cutOff = { agentId: "c", isFound: true, isCutOff: true, phones: [{ phoneId: "p", result: PhoneResult.Done }] };
  const many = (outcomes: Parameters<typeof toManyCutOffNotice>[0], exit?: AgentExit) => toManyCutOffNotice(outcomes, (id) => `Agent ${id}`, toPhoneName, exit);
  assert.deepEqual(many([gone("a"), cutOff]), { tone: Tone.Good, title: "1 agent can't use your phones any more.", lines: ["Agent a isn't connected any more."] });
  assert.deepEqual(many([gone("a"), gone("b")]), { tone: Tone.Attention, title: "Nothing was disconnected.", lines: ["Agent a and Agent b aren't connected any more."] });
  assert.deepEqual(many([gone("a"), { ...gone("b"), isFound: true }]).lines, ["Agent b is still connected. Try again.", "Agent a isn't connected any more."]);
  assert.deepEqual(many([gone("a")], AgentExit.Remove), { tone: Tone.Attention, title: "Nothing was removed.", lines: ["Agent a isn't connected any more."] });
});

test("removing an agent that was signed out never says it was connected", () => {
  const removed = { agentId: "a", isFound: true, isCutOff: true, phones: [{ phoneId: "p", result: PhoneResult.Offline }] };
  const kept = { agentId: "b", isFound: true, isCutOff: false, phones: [] };
  const many = (outcomes: (typeof removed | typeof kept)[]) => toManyCutOffNotice(outcomes, (id) => `Agent ${id}`, toPhoneName, AgentExit.Remove);
  assert.deepEqual(toAgentCutOffNotice(removed, "Cursor", ["Pixel 9"], toPhoneName, AgentExit.Remove), { tone: Tone.Good, title: "Removed Cursor.", lines: ["Pixel 9 will drop it when it's back online."] });
  assert.deepEqual([many([removed]).title, many([kept]).title, many([kept]).lines[0], many([removed, kept]).lines[0]], ["Removed 1 agent.", "Nothing was removed.", "Agent b wasn't removed. Try again.", "Agent b wasn't removed. Try again."]);
  for (const result of Object.values(PhoneResult)) {
    const notice = toDirectCutOffNotice(result, "Codex", "Pixel 9", AgentExit.Remove);
    assert.match(notice.title, /^Removed Codex from Pixel 9\.$|^Pixel 9 hasn't removed Codex yet\.$|^Codex wasn't removed from Pixel 9\.$/, result);
  }
});

test("a pause is claimed only when the phone confirmed it, and no reply says it may have paused", () => {
  assert.deepEqual(toPauseNotice(PhoneResult.Done, "Pixel 9", null), { tone: Tone.Good, title: "Paused Receptor on Pixel 9.", lines: ["Resume it in Receptor on Pixel 9."] });
  assert.equal(toPauseNotice(PhoneResult.Done, "Pixel 9", "Claude").title, "Paused Claude on Pixel 9.");
  assert.deepEqual(toPauseNotice(PhoneResult.NoAnswer, "Pixel 9", null).lines, ["Receptor may have paused. Check Receptor on Pixel 9."]);
  assert.deepEqual(toPauseNotice(PhoneResult.NeedsUpdate, "Pixel 9", null).lines, ["Update Receptor on Pixel 9 to do this from here."]);
  for (const result of NOT_DONE) assert.doesNotMatch(toPauseNotice(result, "Pixel 9", null).title, /^Paused/, result);
});

test("pausing every phone says what each phone did", () => {
  const outcomes = [{ phoneId: "p", result: PhoneResult.Done }, { phoneId: "t", result: PhoneResult.Offline }, { phoneId: "s", result: PhoneResult.NoAnswer }];
  assert.deepEqual(toPauseEveryNotice(outcomes, toPhoneName), {
    tone: Tone.Attention, title: "Paused Receptor on Pixel 9.",
    lines: ["Galaxy Tab S9 is disconnected and wasn't paused.", "No reply from Spare phone. Check Receptor on the phone.", "Resume Receptor on the phone to use it again."],
  });
  assert.equal(toPauseEveryNotice(outcomes.slice(1), toPhoneName).title, "No phone confirmed the pause.");
  assert.equal(toPauseEveryNotice([outcomes[0], { phoneId: "t", result: PhoneResult.Done }], toPhoneName).tone, Tone.Good);
});

test("every refusal of the relay says what happened and what to do", () => {
  for (const error of Object.values(ApiError)) {
    const { title, lines } = toFailedNotice({ kind: "refused", error });
    assert.ok(title.endsWith(".") && lines.length === 1 && lines[0].endsWith("."), String(error));
  }
  assert.equal(toFailedNotice({ kind: "unreachable" }).lines[0], "Check whether it changed, then try again.");
  assert.match(toReadFailureText({ kind: "unreachable" }), /try again\.$/);
});
