import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import type { SetSummary } from "../../src/sets/set-lifecycle.ts";
import { RelayWorld, signInAgent } from "./support/relay-world.ts";
import { waitFor } from "./support/wait-for.ts";

const CLAIM_MS = 30_000;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

async function openAddition() {
  const { owner, phones: [old, other], agent, tokens } = await signInAgent(world, ["Pixel", "Tablet"]);
  const fresh = await owner.addPhone("Fresh");
  const [id] = await world.callObject<string[]>("OWNER", owner.identity.subject, "listAgentSets");
  const listDevices = async () => (await world.callObject<SetSummary | null>("AGENT_SET", id, "findSummary", owner.identity.subject))?.members.map(({ device }) => device);
  const read = async (device: string) => (await agent.call(tokens, device)).text();
  return { old, other, fresh, id, listDevices, read };
}

test("a phone replaces another in the running relay, and the AI app's own sign-in reaches it", async () => {
  const { old, other, fresh, id, listDevices, read } = await openAddition();
  const started = await fresh.startAddition(id, "pixel");
  assert.equal(fresh.connections.length, 0);
  assert.deepEqual(await fresh.finishAddition(id, started), { device: "fresh" });
  assert.deepEqual(await listDevices(), ["tablet", "fresh"]);
  assert.match(await read("fresh"), /Hello from Fresh/);
  assert.match(await read("tablet"), /Hello from Tablet/);
  await waitFor(() => old.connections.length === 0, "the replaced phone drops the agent");
  assert.deepEqual([other.connections.length, fresh.connections.length], [1, 1]);
});

for (const [object, method, when, isAdded] of [
  ["OWNER", "listAgentSets", "before", true], ["AGENT_SET", "claimPhoneAddition", "before", true], ["AGENT_SET", "claimPhoneAddition", "after", true],
  ["AGENT_SET", "listAdditionRecipients", "before", false], ["AGENT_SET", "finishPhoneAddition", "before", false], ["AGENT_SET", "finishPhoneAddition", "after", true],
  ["PHONE", "queueEnding", "before", true], ["PHONE", "queueEnding", "after", true],
] as const) {
  test(`a relay stopped ${when} ${method} never leaves the AI app without both phones`, async () => {
    const { old, fresh, id, listDevices, read } = await openAddition();
    const started = await fresh.startAddition(id, "pixel");
    await world.stopOnce(object, method, when);
    await fresh.finishAddition(id, started);
    assert.equal(await world.countUnusedStops(), 0);
    const kept = await listDevices();
    assert.ok(kept?.includes("pixel") !== kept?.includes("fresh"));
    await world.skipTime(CLAIM_MS);
    await fresh.finishAddition(id, started);
    assert.deepEqual(await listDevices(), isAdded ? ["tablet", "fresh"] : ["pixel", "tablet"]);
    assert.match(await read(isAdded ? "fresh" : "pixel"), /Hello from/);
    await world.callObject("AGENT_SET", id, "testAlarm");
    await waitFor(() => fresh.connections.length === (isAdded ? 1 : 0), "the new phone keeps only access that was saved");
    await waitFor(() => old.connections.length === (isAdded ? 0 : 1), "the replaced phone drops the agent only once another took its place");
  });
}
