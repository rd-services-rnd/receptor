import { test } from "node:test";
import assert from "node:assert/strict";
import { toAgentExit, toManyExit, toPhoneExit } from "../../client/src/agents/agent-exit.ts";
import { findAgentHost, findPhoneNameById, hasLookalike, toAgentName, toAppPlace, toDistinctAgentName } from "../../client/src/agents/agent-names.ts";
import { isEndingSoon, toAgentStateText, toEndingText } from "../../client/src/agents/agent-state.ts";
import { findConnectionNote, toConnectionStateText, toModeText } from "../../client/src/agents/connection-state.ts";
import { AgentState } from "../../src/api/owner-api.ts";
import { AGENTS, buildAgent, buildConnection, buildOverview, NOW_MS, OFFLINE_TABLET, PIXEL, TABLET } from "../browser/support/owner-api-fixtures.ts";

const DAY = 86_400_000;
const overview = buildOverview();

test("connections of the same app carry a short id, and an app connected once doesn't", () => {
  const names = AGENTS.map((agent) => toDistinctAgentName(agent, AGENTS));
  assert.deepEqual(names, ["Claude (3f9a2b)", "Claude Code", "ChatGPT", "Claude (81c4d0)", "Cursor", "Claude (e5f6a7)"]);
});

test("an agent named after the owner or Receptor, or drawn like another agent, carries a short id", () => {
  const nameOf = (appName: string) => toDistinctAgentName(buildAgent({ id: "abcdef123", appName }), AGENTS);
  assert.deepEqual(["You", "receptor", "\uFF39ou"].map(nameOf), ["You (abcdef)", "receptor (abcdef)", "\uFF39ou (abcdef)"]);
  for (const hidden of ["\u034F", "\uFE0F", "\u00AD", "\u200D"]) assert.equal(nameOf(`Cur${hidden}sor`), `Cur${hidden}sor (abcdef)`);
  assert.equal(nameOf("Your agent"), "Your agent");
});

test("two agents look alike only when both the name and the address match", () => {
  const [claude, ...others] = AGENTS;
  assert.deepEqual(AGENTS.map((agent) => hasLookalike(agent, AGENTS)), [true, false, false, true, false, true]);
  assert.equal(hasLookalike(claude, [claude]), false);
  assert.equal(hasLookalike(claude, [claude, buildAgent({ id: "other", appHost: "claude.example" })]), false);
  assert.equal(hasLookalike(others[0], [claude, others[0]]), false);
});

test("an app without a name is called by its address, and one on a computer says so rather than localhost", () => {
  assert.equal(toAgentName({ appName: null, appHost: "app.example" }), "app.example");
  assert.equal(toAgentName({ appName: "  ", appHost: null }), "Unnamed agent");
  assert.equal(toAgentName({ appName: null, appHost: "localhost" }), "Unnamed agent");
  assert.equal(findAgentHost(buildAgent({ appHost: "127.0.0.1" })), "On a computer");
  assert.equal(findAgentHost(buildAgent({ appName: null, appHost: "app.example" })), null);
  assert.equal(toAppPlace({ appName: "Claude Code", appHost: "localhost" }), "Claude Code");
});

test("hidden characters in a name are shown, so one app can't pass for another", () => {
  assert.equal(toAgentName({ appName: "Claude\u202Eevil\u200B", appHost: null }), "Claude[U+202E]evil[U+200B]");
  assert.equal(findPhoneNameById({ phones: [{ ...OFFLINE_TABLET, name: "Tab\u2066let" }] }, TABLET), "Tab[U+2066]let");
  assert.equal(findPhoneNameById(overview, "ffffffffffff"), "a phone that isn't linked any more");
});

test("each state has its own words, and a sign-in that ended on one phone names that phone", () => {
  const word = (changes: object) => toAgentStateText(buildAgent(changes), overview, NOW_MS).word;
  assert.equal(word({}), "Signed in");
  assert.equal(word({ state: AgentState.SigningIn }), "Sign-in not finished");
  assert.equal(word({ state: AgentState.SignedOut }), "Signed out");
  assert.equal(word({ state: AgentState.Ending }), "Disconnecting");
  assert.equal(word({ signInEndsAtMs: NOW_MS + 2 * DAY }), "Sign-in ends soon");
  assert.equal(word({ phones: [{ phoneId: PIXEL, device: "p", isSignedOut: false }, { phoneId: TABLET, device: "t", isSignedOut: true }] }), "Signed out on Galaxy Tab S9");
  assert.equal(isEndingSoon(buildAgent({ signInEndsAtMs: null }), NOW_MS), false);
});

test("an agent being disconnected says which phones still have to drop it, and which of them are disconnected", () => {
  const ending = (endingPhoneIds: string[]) => toEndingText(buildAgent({ state: AgentState.Ending, endingPhoneIds }), overview);
  assert.equal(ending([]), "It can't use your phones any more.");
  assert.equal(ending([PIXEL]), "It can't use your phones any more. Pixel 9 still has to drop it.");
  assert.equal(ending([TABLET]), "It can't use your phones any more. Galaxy Tab S9 still has to drop it, and is disconnected.");
  assert.equal(ending([PIXEL, TABLET]), "It can't use your phones any more. Pixel 9 and Galaxy Tab S9 still have to drop it, and some are disconnected.");
});

test("a phone's own word on an agent: signed out comes before paused, and an unknown sign-in is never called signed out", () => {
  const signIn = (state: "valid" | "ends_soon" | "signed_out" | "unknown", reason: string | null = null) => ({ state, reason, refreshExpiresMs: null, lastRefreshMs: null });
  const word = (changes: object) => toConnectionStateText(buildConnection(changes)).word;
  assert.equal(word({}), "Signed in");
  assert.equal(word({ isPaused: true }), "Paused");
  assert.equal(word({ isPaused: true, signIn: signIn("signed_out") }), "Signed out");
  assert.equal(word({ signIn: signIn("unknown") }), "Sign-in unknown");
  assert.equal(word({ isPaused: true, signIn: signIn("unknown") }), "Paused");
  assert.equal(findConnectionNote(buildConnection({ isPaused: true })), "Resume it on the phone");
  assert.match(findConnectionNote(buildConnection({ signIn: signIn("signed_out", "signed_out_reused") })) ?? "", /^[A-Z]/);
  assert.equal(findConnectionNote(buildConnection({ signIn: signIn("signed_out", "constructor") })), null);
});

test("a signed-in agent is disconnected, and one that is signed out or never finished signing in is removed", () => {
  const exits = Object.fromEntries(Object.values(AgentState).map((state) => [state, toAgentExit({ state })]));
  assert.deepEqual(exits, { [AgentState.SignedIn]: "Disconnect", [AgentState.SignedOut]: "Remove", [AgentState.SigningIn]: "Remove", [AgentState.Ending]: "Remove" });
  const [signedIn, signedOut] = [buildAgent(), buildAgent({ state: AgentState.SignedOut })];
  assert.deepEqual([toManyExit([signedIn, signedIn]), toManyExit([signedOut]), toManyExit([signedIn, signedOut])], ["Disconnect", "Remove", "Remove"]);
});

test("on a phone's page an agent signed out there is removed, whatever the account says", () => {
  const signedOut = buildConnection({ signIn: { state: "signed_out", reason: null, refreshExpiresMs: null, lastRefreshMs: null } });
  const placed = buildAgent({ phones: [{ phoneId: PIXEL, device: "pixel-9", isSignedOut: true }] });
  assert.deepEqual([toPhoneExit(buildAgent(), buildConnection(), PIXEL), toPhoneExit(null, buildConnection(), PIXEL), toPhoneExit(buildAgent(), null, PIXEL)], ["Disconnect", "Disconnect", "Disconnect"]);
  assert.deepEqual([toPhoneExit(buildAgent(), signedOut, PIXEL), toPhoneExit(null, signedOut, PIXEL), toPhoneExit(placed, null, PIXEL), toPhoneExit(buildAgent({ state: AgentState.SigningIn }), null, PIXEL)], ["Remove", "Remove", "Remove", "Remove"]);
});

test("a mode reads as the phone names it, and an unknown one is shown as it came", () => {
  assert.deepEqual(["ask_me_first", "full_access", "toString", "later_mode", null, ""].map(toModeText), ["Ask me first", "Full access", "toString", "later_mode", null, null]);
});

test("a connection whose only phone was replaced says it is waiting, and never that its sign-in ends soon", () => {
  const waiting = buildAgent({ state: AgentState.SignedIn, phones: [], signInEndsAtMs: NOW_MS + DAY });
  assert.deepEqual(toAgentStateText(waiting, overview, NOW_MS), { tone: "ask", word: "Waiting for a phone" });
  assert.equal(isEndingSoon(waiting, NOW_MS), false);
});
