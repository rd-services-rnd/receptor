import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { AgentState } from "../../src/api/owner-api.ts";
import { parseEnrolGrant } from "../../src/owner/enrol-grant.ts";
import { PHONE_AGENTS_REFUSAL_STATUS } from "../../src/api/phone-agents-replies.ts";
import { parseControlRoute } from "../../src/control/control-input.ts";
import { buildSetRecord, SetPhase, toPhase } from "../../src/sets/set-record.ts";
import { listPhoneAgents, phoneAgentsWorld } from "../support/phone-agents-world.ts";

const contract = JSON.parse(readFileSync(new URL("../../../../protocol/phone-agents.json", import.meta.url), "utf8"));

test("the list is at the pinned call and carries exactly the pinned fields and states", async () => {
  assert.equal(parseControlRoute(contract.list.call.path, contract.list.call.method), "phone-agents");
  assert.deepEqual(contract.list.states, [AgentState.SignedIn, AgentState.SignedOut]);
  const { agents } = await (await listPhoneAgents(await phoneAgentsWorld())).json();
  assert.deepEqual(Object.keys(agents[0]).sort(), [...contract.list.agentFields].sort());
  for (const phone of agents[0].phones) assert.deepEqual(Object.keys(phone).sort(), [...contract.list.phoneFields].sort());
});

test("each refusal of the list has the pinned field and status", () => {
  assert.equal(contract.refusalField, "error");
  assert.deepEqual(Object.keys(PHONE_AGENTS_REFUSAL_STATUS).sort(), [...contract.list.refusals].sort());
  for (const [refusal, status] of Object.entries(PHONE_AGENTS_REFUSAL_STATUS)) assert.equal(contract.refusalStatuses[refusal], status);
});

test("a phone that can add itself says so when it enrols, with the pinned field", () => {
  const { call, field, exampleRequest, waitSeconds } = contract.enrol;
  assert.equal(parseControlRoute(call.path, call.method), "enrol");
  assert.equal(exampleRequest[field], true);
  assert.equal(parseEnrolGrant(exampleRequest)?.joinsAgents, true);
  assert.equal(toPhase(buildSetRecord("client", 0), SetPhase.Waiting, 0).phaseEndsAtMs, waitSeconds * 1000);
  const { [field]: _, ...older } = exampleRequest;
  assert.equal(parseEnrolGrant(older)?.joinsAgents, false);
});
