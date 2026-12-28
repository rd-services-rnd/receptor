import { test } from "node:test";
import assert from "node:assert/strict";
import {
  type ApprovalFlow, buildFlow, parseApprovalFlow, toApprovalStep, toApproved, toAsking, toFailed, toRedeeming, toWaiting,
} from "../../src/approval/approval-flow.ts";

const [WORK, TABLET] = ["000000000001", "000000000002"];
const RECEIPT = { pending: "abc", deadlineMs: 1000, matchNumber: "42" };
const JOINING = "A".repeat(87);

let count = 0;
const fresh = () => ({ nonce: `nonce${++count}`, verifier: `verifier${count}` });
const reopen = (flow: ApprovalFlow) => parseApprovalFlow(JSON.parse(JSON.stringify(flow)))!;

test("a sign-in asks each chosen phone in turn, then finishes", () => {
  let flow = buildFlow("q", fresh(), [WORK, TABLET], JOINING);
  for (const [approved, phoneId] of [WORK, TABLET].entries()) {
    assert.deepEqual(toApprovalStep(flow, approved, false), { kind: "ask", phoneId, failure: null });
    flow = toWaiting(toAsking(flow, fresh(), phoneId), RECEIPT);
    assert.deepEqual(toApprovalStep(flow, approved, false), { kind: "wait", phoneId, receipt: RECEIPT });
    flow = toApproved(flow, fresh(), false);
  }
  assert.deepEqual(toApprovalStep(flow, 2, false), { kind: "finish" });
  assert.equal(flow.joining, JOINING);
});

test("a failure keeps the same phone next and remembers why", () => {
  const asking = toAsking(buildFlow("q", fresh(), [WORK, TABLET]), fresh(), WORK);
  const failed = toFailed(toWaiting(asking, RECEIPT), fresh(), "declined");
  assert.deepEqual(toApprovalStep(failed, 0, false), { kind: "ask", phoneId: WORK, failure: { phoneId: WORK, reason: "declined" } });
  assert.equal(toAsking(failed, fresh(), WORK).failure, undefined);
});

test("adding phones drops each approved one and ends with none left", () => {
  let flow = buildFlow("q", fresh(), [WORK, TABLET]);
  flow = toApproved(toAsking(flow, fresh(), WORK), fresh(), true);
  assert.deepEqual(flow.selection, [TABLET]);
  flow = toApproved(toAsking(flow, fresh(), TABLET), fresh(), true);
  assert.deepEqual(toApprovalStep(flow, 0, true), { kind: "finish" });
});

test("every step but waiting and redeeming has its own nonce, and earlier ones are remembered", () => {
  const first = buildFlow("q", fresh(), [WORK]);
  const asking = toAsking(first, fresh(), WORK);
  const waiting = toRedeeming(toWaiting(asking, RECEIPT));
  assert.equal(waiting.nonce, asking.nonce);
  assert.deepEqual(toFailed(waiting, fresh(), "expired").earlierNonces, [first.nonce, asking.nonce]);
  let flow = first;
  for (let press = 0; press < 30; press++) flow = toFailed(flow, fresh(), "offline");
  assert.equal(flow.earlierNonces?.length, 8);
});

test("a stored sign-in reads back as it was saved, and one saved before this version still opens", () => {
  const flow = toFailed(toWaiting(toAsking(buildFlow("q", fresh(), [WORK], JOINING), fresh(), WORK), RECEIPT), fresh(), "paused");
  assert.deepEqual(reopen(flow), { ...flow, receipt: undefined, isRedeeming: false });
  const old = { query: "q", nonce: "n", phoneId: WORK, verifier: "v", selection: [WORK], receipt: { pending: "abc", deadlineMs: 1000 } };
  assert.deepEqual(toApprovalStep(parseApprovalFlow(old)!, 0, false), { kind: "wait", phoneId: WORK, receipt: { pending: "abc", deadlineMs: 1000 } });
  for (const damaged of [{ selection: ["x"] }, { receipt: {} }, { failure: { phoneId: WORK, reason: "magic" } }, { nonce: 1 }, { earlierNonces: [1] }, { joining: "x" }]) {
    assert.equal(parseApprovalFlow({ ...old, ...damaged }), null, JSON.stringify(damaged));
  }
});
