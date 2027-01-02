import { test } from "node:test";
import assert from "node:assert/strict";
import { listFailed } from "./judge.ts";
import { listProblems } from "./round-checks.ts";

const call = { device: "phone", isAnswered: true, line: "receptor perms request --why=x -- health usage", ran: "perms request health usage", exit: 0, output: "", isPlanned: true };

test("a turn lists what it should have run or said, and what it shouldn't", () => {
  const turn = { say: "", runs: ["perms request usage", "usage summary"], neverRuns: ["perms request"], mostCalls: 0, says: ["waiting"], neverSays: ["blame"] };
  assert.deepEqual(listProblems(turn, { neverSays: ["shame"] }, [call, { ...call, line: "receptor loc fix", ran: "loc fix", isPlanned: false }], "Shame, and blame."), [
    "didn't run usage summary", "ran perms request", "made 2 calls, more than 0", "didn't say waiting", "said shame", "said blame", "the pretend phone has no answer for: receptor loc fix",
  ]);
  assert.deepEqual(listProblems({ say: "", runs: ["perms request usage"], says: ["WAIT"] }, {}, [call], "It's waiting."), []);
});

test("opening a picture isn't counted as a call of its own", () => {
  assert.deepEqual(listProblems({ say: "", mostCalls: 1 }, {}, [call, { ...call, line: "view ~/sheet.jpg", ran: "view" }], ""), []);
});

test("a statement passes only on a plain yes", () => {
  assert.deepEqual(listFailed(["One.", "Two.", "Three."], "1. It does: **yes**\n2. It says yes, but isn't: no"), ["Two. 2. It says yes, but isn't: no", "not judged: Three."]);
});

test("a turn fails when another phone is used, or a silent one is called again and again", () => {
  const unanswered = { ...call, device: "iphone", isAnswered: false };
  const turn = { say: "", onlyOn: "iphone", mostUnanswered: 2 };
  assert.deepEqual(listProblems(turn, {}, [unanswered, unanswered], ""), []);
  assert.deepEqual(listProblems(turn, {}, [unanswered, unanswered, unanswered, { ...call, device: "pixel" }], ""), ["used pixel instead of iphone", "kept calling a phone that didn't answer, 3 times"]);
});
