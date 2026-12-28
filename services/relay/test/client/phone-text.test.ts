import { test } from "node:test";
import assert from "node:assert/strict";
import { listPhoneAgentRows } from "../../client/src/phones/phone-agent-rows.ts";
import { countRefusals, findLatestRefusal, findToDropText, listRefusals, REFUSAL_LABELS, toPhoneStateText } from "../../client/src/phones/phone-state.ts";
import { PhoneList, toReadProblemText } from "../../client/src/phones/read-problem.ts";
import { PhoneReadFailure } from "../../src/api/owner-api.ts";
import { RelayRefusalKind } from "../../src/phone/phone-status.ts";
import { AGENTS, buildConnection, buildPhone, CLAUDE, CLAUDE_CODE, CONNECTIONS, OFFLINE_TABLET, PIXEL, TABLET } from "../browser/support/owner-api-fixtures.ts";

test("a phone's agents join what the phone says with what the relay knows, newest first", () => {
  const rows = listPhoneAgentRows(AGENTS, PIXEL, CONNECTIONS);
  assert.deepEqual(rows.map(({ name }) => name), ["Claude (3f9a2b)", "Claude Code", "Claude (81c4d0)", "Codex", "ChatGPT"]);
  assert.deepEqual(rows.filter(({ agent }) => agent === null).map(({ connection }) => connection?.ref), ["q7w6e5"]);
});

test("an agent the phone doesn't list yet still shows, once, without the phone's word on it", () => {
  const rows = listPhoneAgentRows(AGENTS, PIXEL, [buildConnection()]);
  assert.equal(rows.length, AGENTS.filter(({ phones }) => phones.some(({ phoneId }) => phoneId === PIXEL)).length);
  assert.equal(rows.find(({ agent }) => agent?.id === CLAUDE)?.connection?.ref, "k3f9q2");
  assert.equal(rows.find(({ agent }) => agent?.id === CLAUDE_CODE)?.connection, null);
});

test("a phone that wasn't read lists the agents the relay knows for it", () => {
  assert.deepEqual(listPhoneAgentRows(AGENTS, TABLET, null).map(({ name, connection }) => [name, connection]), [["Claude (3f9a2b)", null], ["Cursor", null]]);
});

test("a connection the relay has no agent for keeps the phone's own name for it", () => {
  const [codex] = listPhoneAgentRows(AGENTS, PIXEL, [buildConnection({ agentId: null, ref: "q7w6e5", name: "Codex" })]).filter(({ connection }) => connection !== null);
  assert.deepEqual([codex.agent, codex.name], [null, "Codex"]);
  const [unnamed] = listPhoneAgentRows([], PIXEL, [buildConnection({ agentId: null, ref: "zzzzzz", name: " " })]);
  assert.equal(unnamed.name, "Unnamed agent");
});

test("a phone is connected, disconnected or not connected yet", () => {
  assert.deepEqual([buildPhone(), OFFLINE_TABLET, buildPhone({ isConnected: false, lastSeenAtMs: null })].map((phone) => toPhoneStateText(phone).word), ["Connected", "Disconnected", "Not connected yet"]);
});

test("refused calls are listed newest first with every kind named, and a kind with none is left out", () => {
  assert.deepEqual(listRefusals(OFFLINE_TABLET).map(({ label, count }) => [label, count]), [["Phone disconnected", 23], ["Agent used a previous sign-in", 4]]);
  assert.equal(countRefusals(OFFLINE_TABLET), 27);
  assert.equal(findLatestRefusal(OFFLINE_TABLET)?.kind, RelayRefusalKind.Offline);
  assert.equal(findLatestRefusal(buildPhone({ refusals: { [RelayRefusalKind.Offline]: { latestMs: 1, count: 0 } } })), null);
  assert.ok(Object.values(RelayRefusalKind).every((kind) => REFUSAL_LABELS[kind].length > 0));
});

test("agents a phone still has to drop are said as happening now or when it returns", () => {
  assert.equal(findToDropText(buildPhone()), null);
  assert.equal(findToDropText(buildPhone({ agentsToDrop: 1 })), "Dropping 1 agent");
  assert.equal(findToDropText({ ...OFFLINE_TABLET, agentsToDrop: 2 }), "Will drop 2 agents when it's back online");
});

test("each reason a phone couldn't be read says what it is, and offers another try only when one could help", () => {
  const phone = buildPhone();
  const read = (reason: PhoneReadFailure, changes = {}) => toReadProblemText({ kind: "phone", reason }, { ...phone, ...changes }, "Pixel 9", PhoneList.Activity);
  assert.deepEqual(read(PhoneReadFailure.NeedsUpdate), { text: "Update Receptor on Pixel 9 to see its Activity here.", canTryAgain: false });
  assert.deepEqual(read(PhoneReadFailure.NeedsUpdate, { platform: "ios" }), { text: "Receptor on iPhone doesn't share its Activity here yet.", canTryAgain: false });
  assert.deepEqual(read(PhoneReadFailure.Private), { text: "Pixel 9 keeps its Activity private.", canTryAgain: false });
  for (const reason of [PhoneReadFailure.Offline, PhoneReadFailure.NoAnswer, PhoneReadFailure.TooManyReads, PhoneReadFailure.Unreadable]) assert.equal(read(reason).canTryAgain, true, reason);
});
