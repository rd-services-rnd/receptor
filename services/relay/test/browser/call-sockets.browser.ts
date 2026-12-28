import { CLAUDE } from "./support/hosts.ts";
import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { GatewayClose } from "../../src/gateway/gateway-frame.ts";
import { type CallerSocket, RelayWorld, type TestOwner } from "./support/relay-world.ts";
import type { AgentTokens, ScriptedAgent } from "./support/scripted-agent.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";
import { waitFor } from "./support/wait-for.ts";

const CLOSED: CallerSocket = { code: GatewayClose.Normal, wasClean: true };

let world: RelayWorld;
let owner: TestOwner;
let phone: ScriptedPhone;
let agent: ScriptedAgent;
let tokens: AgentTokens;

before(async () => {
  world = await RelayWorld.open();
  owner = world.createOwner();
  phone = await owner.addPhone("Pixel");
  agent = owner.createAgent(CLAUDE);
  tokens = await agent.signIn(owner.cookie, [phone.id]);
});
after(() => world.close());

const REQUESTS: [string, () => Promise<{ status: number; text(): Promise<string> }>][] = [
  ["an agent's call", () => agent.call(tokens, "pixel")],
  ["the dashboard's read of the connections", () => owner.get(`/api/phone/connections?phone=${phone.id}`)],
  ["the dashboard's read of Activity", () => owner.get(`/api/phone/activity?phone=${phone.id}`)],
];

for (const [name, send] of REQUESTS) {
  test(`${name} leaves no socket waiting for the phone's object once it is answered`, async () => {
    const earlier = (await world.listCallerSockets()).length;
    const res = await send();
    assert.equal(res.status, 200);
    await res.text();
    const listNew = async () => (await world.listCallerSockets()).slice(earlier);
    await waitFor(async () => (await listNew()).every(({ code }) => code !== null), "the phone's object closed its side");
    assert.deepEqual(await listNew(), [CLOSED]);
  });
}
