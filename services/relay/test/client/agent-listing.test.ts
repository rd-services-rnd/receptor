import { test } from "node:test";
import assert from "node:assert/strict";
import { AgentFilter, countUsedToday, isUnused, listPhoneAgents, listShownAgents, sortByLastUse } from "../../client/src/agents/agent-listing.ts";
import { AgentState } from "../../src/api/owner-api.ts";
import { AGENTS, buildAgent, buildManyAgents, buildOverview, CHATGPT, CLAUDE, CLAUDE_CODE, CLAUDE_OLD, CURSOR, NOW_MS, TABLET, UNFINISHED } from "../browser/support/owner-api-fixtures.ts";

const DAY = 86_400_000;
const NEVER_USED = { lastUsedAtMs: null, callsToday: 0 };

test("agents are listed by when they were last used, and those never used by when they signed in", () => {
  assert.deepEqual(sortByLastUse([...AGENTS].reverse()).map(({ id }) => id), [CLAUDE, CLAUDE_CODE, CLAUDE_OLD, CHATGPT, CURSOR, UNFINISHED]);
  const older = buildAgent({ id: "a", ...NEVER_USED, signedInAtMs: NOW_MS - 9 * DAY });
  const newer = buildAgent({ id: "b", ...NEVER_USED, signedInAtMs: NOW_MS - DAY });
  assert.deepEqual(sortByLastUse([older, newer]).map(({ id }) => id), ["b", "a"]);
});

test("each filter shows only its own states, and every agent is in exactly one of them", () => {
  const overview = buildOverview({ agents: [...AGENTS, buildAgent({ id: "ending", state: AgentState.Ending })] });
  const list = (filter: AgentFilter) => listShownAgents(overview, filter, "").map(({ id }) => id).sort();
  assert.deepEqual(list(AgentFilter.SignedIn), [CLAUDE, CLAUDE_CODE, CHATGPT].sort());
  assert.deepEqual(list(AgentFilter.SignedOut), [CLAUDE_OLD, CURSOR].sort());
  assert.deepEqual(list(AgentFilter.Unfinished), [UNFINISHED, "ending"].sort());
  assert.equal(list(AgentFilter.All).length, overview.agents.length);
});

test("find looks at the app, its address, the short id and the phone's name", () => {
  const find = (query: string) => listShownAgents(buildOverview(), AgentFilter.All, query).map(({ id }) => id);
  assert.deepEqual(find(" CLAUDE code "), [CLAUDE_CODE]);
  assert.deepEqual(find("cursor.com"), [CURSOR]);
  assert.deepEqual(find(CLAUDE_OLD.slice(0, 6)), [CLAUDE_OLD]);
  assert.deepEqual(find("galaxy tab"), [CLAUDE, CURSOR]);
  assert.deepEqual(find("on a computer"), [CLAUDE_CODE]);
  assert.deepEqual(find("nothing like this"), []);
});

test("an agent counts as unused only when it signed in and never made a call", () => {
  const unused = (changes: object) => isUnused(buildAgent({ ...NEVER_USED, signedInAtMs: NOW_MS - 5 * DAY, ...changes }), NOW_MS);
  assert.equal(unused({}), true);
  assert.equal(unused({ state: AgentState.SignedOut }), true);
  assert.equal(unused({ lastUsedAtMs: NOW_MS - 90 * DAY }), false);
  assert.equal(unused({ callsToday: 1 }), false);
  assert.equal(unused({ signedInAtMs: NOW_MS - 3_600_000 }), false);
  assert.equal(unused({ signedInAtMs: null }), false);
  assert.equal(unused({ signedInAtMs: null, state: AgentState.SignedOut }), false);
  assert.equal(unused({ state: AgentState.SigningIn }), false);
  assert.equal(unused({ state: AgentState.Ending }), false);
});

test("a phone's agents and the day's users are counted from the same list", () => {
  assert.deepEqual(listPhoneAgents(AGENTS, TABLET).map(({ id }) => id), [CLAUDE, CURSOR]);
  assert.equal(countUsedToday(AGENTS), 2);
  assert.equal(countUsedToday(buildManyAgents(60)), 5);
});
