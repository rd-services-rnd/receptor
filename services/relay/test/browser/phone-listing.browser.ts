import { CLAUDE } from "./support/hosts.ts";
import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { RelayWorld, type TestOwner } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";
import { waitFor } from "./support/wait-for.ts";

const MINUTE_MS = 60_000;
const SHORT_REF = "ab12cd34";

interface StoredMember { connectionRef?: string }
interface StoredSet { set: { members: StoredMember[] } }

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const createGrantRef = () => randomBytes(16).toString("hex");
const listSets = (owner: TestOwner) => world.callObject<string[]>("OWNER", owner.identity.subject, "listAgentSets");
const readMember = async (id: string) => (await world.callObject<StoredSet>("AGENT_SET", id, "testRead")).set.members[0];
const countListings = (phone: ScriptedPhone) => phone.requests.filter(({ path }) => path === "/health").length;

async function signIn(ref: string) {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  phone.nextConnection = { ref };
  const agent = owner.createAgent(CLAUDE);
  const tokens = await agent.signIn(owner.cookie, [phone.id]);
  const [id] = await listSets(owner);
  return { owner, phone, agent, tokens, id };
}

async function reconnect(phone: ScriptedPhone, change: () => void): Promise<void> {
  await world.skipTime(MINUTE_MS);
  await phone.goOffline();
  change();
  const asked = countListings(phone);
  await phone.goOnline();
  await waitFor(() => countListings(phone) > asked, "the phone is asked for its list");
  await new Promise((resolve) => setTimeout(resolve, 300));
}

test("an agent whose reference changes in an app update stays signed in, and the relay learns the new one", async () => {
  const { phone, agent, tokens, id } = await signIn(SHORT_REF);
  const updatedRef = createGrantRef();
  await reconnect(phone, () => phone.changeRef(phone.connections[0], updatedRef));
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
  assert.equal((await readMember(id)).connectionRef, SHORT_REF);

  await world.skipTime(16 * MINUTE_MS);
  const renewed = await (await agent.refresh(tokens)).json() as typeof tokens;
  assert.equal((await agent.call(renewed, "pixel")).status, 200);
  assert.equal((await readMember(id)).connectionRef, updatedRef);
  await reconnect(phone, () => {});
  assert.equal((await agent.call(renewed, "pixel")).status, 200);
});

test("an agent leaves the relay when the phone no longer lists the reference of its grant", async () => {
  const { owner, phone, agent, tokens } = await signIn(createGrantRef());
  await reconnect(phone, () => { phone.connections = []; });
  await waitFor(async () => (await listSets(owner)).length === 0, "the relay drops the agent");
  assert.equal((await agent.call(tokens, "pixel")).status, 401);
  assert.deepEqual(phone.listNarrowKinds(), []);
});

test("an agent stays when the phone lists the reference of its grant", async () => {
  const { phone, agent, tokens } = await signIn(createGrantRef());
  await reconnect(phone, () => {});
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
});

test("an agent with a short reference the phone doesn't list stays", async () => {
  const { phone, agent, tokens } = await signIn(SHORT_REF);
  await reconnect(phone, () => { phone.connections = []; });
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
});

for (const [what, listing] of [
  ["has no connections in it", {}], ["isn't a list", { connections: "none" }], ["has an unreadable reference", { connections: [{ ref: "NOT A REF" }] }],
] as const) {
  test(`a phone's answer that ${what} changes nothing`, async () => {
    const { phone, agent, tokens } = await signIn(createGrantRef());
    await reconnect(phone, () => { phone.listing = listing; });
    assert.equal((await agent.call(tokens, "pixel")).status, 200);
  });
}
