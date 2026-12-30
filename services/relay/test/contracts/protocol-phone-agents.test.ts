import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { AgentState } from "../../src/api/owner-api.ts";
import { asksInApp, parseEnrolGrant } from "../../src/owner/enrol-grant.ts";
import { PHONE_AGENTS_REFUSAL_STATUS } from "../../src/api/phone-agents-replies.ts";
import { parseControlRoute } from "../../src/control/control-input.ts";
import { buildSetRecord, SetPhase, toPhase } from "../../src/sets/set-record.ts";
import { additionWorld } from "../support/phone-addition-world.ts";
import { listPhoneAgents, phoneAgentsWorld } from "../support/phone-agents-world.ts";

const contract = JSON.parse(readFileSync(new URL("../../../../protocol/phone-agents.json", import.meta.url), "utf8"));

test("the list is at the pinned call and carries exactly the pinned fields and states", async () => {
  assert.equal(parseControlRoute(contract.list.call.path, contract.list.call.method), "phone-agents");
  assert.deepEqual(contract.list.states, [AgentState.SignedIn, AgentState.SignedOut]);
  const { agents } = await (await listPhoneAgents(await phoneAgentsWorld())).json();
  assert.deepEqual(Object.keys(agents[0]).sort(), [...contract.list.agentFields].sort());
  for (const phone of agents[0].phones) assert.deepEqual(Object.keys(phone).sort(), [...contract.list.phoneFields].sort());
});

test("each refusal has the pinned field and status", () => {
  assert.equal(contract.refusalField, "error");
  assert.deepEqual(PHONE_AGENTS_REFUSAL_STATUS, contract.refusalStatuses);
  const refusals = new Set([contract.list, contract.start, contract.finish].flatMap((call) => call.refusals));
  assert.deepEqual([...refusals].sort(), Object.keys(contract.refusalStatuses).sort());
});

test("adding a phone starts and finishes at the pinned calls, with exactly the pinned fields", async () => {
  const world = await additionWorld();
  const { start, finish } = contract;
  const toPath = ({ call }: { call: { path: string } }) => call.path.replace("{id}", world.agentId);
  assert.equal(parseControlRoute(toPath(start), start.call.method), "phone-addition");
  assert.equal(parseControlRoute(toPath(finish), finish.call.method), "phone-addition-finish");
  const nowMs = Date.now();
  const { reply } = await world.requestStart();
  assert.deepEqual(Object.keys(reply).sort(), [...start.replyFields].sort());
  assert.ok(Math.abs(reply.expiresAtMs - nowMs - start.ticketSeconds * 1000) < 5_000);
  const required = start.authorizeParams.filter((param: string) => !start.optionalAuthorizeParams.includes(param));
  assert.deepEqual([...new URLSearchParams(reply.authorizeQuery).keys()].sort(), required.sort());
  assert.deepEqual(Object.keys(finish.exampleRequest).sort(), ["location", "ticket"]);
  assert.deepEqual(Object.keys(await world.finish(reply)), finish.replyFields);
  assert.deepEqual(Object.keys((await world.requestStart()).reply), [contract.refusalField]);
});

test("a phone that can add itself says so when it enrols, with the pinned field", () => {
  const { call, field, page, exampleRequest, waitSeconds } = contract.enrol;
  assert.equal(parseControlRoute(call.path, call.method), "enrol");
  assert.equal(exampleRequest[field], true);
  assert.equal(parseEnrolGrant(exampleRequest)?.joinsAgents, true);
  assert.equal(toPhase(buildSetRecord("client", 0), SetPhase.Waiting, 0).phaseEndsAtMs, waitSeconds * 1000);
  const { [field]: _, ...older } = exampleRequest;
  assert.equal(parseEnrolGrant(older)?.joinsAgents, false);
  assert.equal(page.path, "/enrol");
  assert.equal(asksInApp(new URLSearchParams(page.query)), true);
  assert.equal(asksInApp(new URLSearchParams()), false);
});
