import * as preact from "preact";
import assert from "node:assert/strict";
import { test } from "node:test";
import { AgentExit } from "../../client/src/agents/agent-exit.ts";
import { buildDisconnectAgentQuestion, buildDisconnectConnectionQuestion, buildDisconnectPhoneQuestion } from "../../client/src/commands/owner-questions.tsx";
import { Tone } from "../../client/src/controls/tone.ts";
import { buildAgent, buildConnection, buildOverview, buildPhone } from "../browser/support/owner-api-fixtures.ts";

const empty = { isCutOff: true, phones: [] };

for (const [target, reply, question] of [
  ["agent", { agents: [] }, () => buildDisconnectAgentQuestion(buildAgent(), buildOverview())],
  ["direct connection", empty, () => buildDisconnectConnectionQuestion("Agent", buildPhone(), buildConnection({ agentId: null }), AgentExit.Disconnect)],
  ["linked connection", empty, () => buildDisconnectConnectionQuestion("Agent", buildPhone(), buildConnection(), AgentExit.Disconnect)],
  ["phone", empty, () => buildDisconnectPhoneQuestion(buildPhone(), ["Agent"])],
] as const) {
  test(`disconnecting the ${target} reports no reply when its result is missing`, async t => {
    Object.assign(globalThis, { React: preact });
    t.after(() => { Reflect.deleteProperty(globalThis, "React"); });
    t.mock.method(globalThis, "fetch", async () => Response.json(reply));
    assert.deepEqual(await question().onConfirm(), {
      tone: Tone.Problem, title: "No reply from Receptor.", lines: ["Check whether it changed, then try again."],
    });
  });
}
