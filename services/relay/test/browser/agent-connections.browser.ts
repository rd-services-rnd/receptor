import { CLAUDE } from "./support/hosts.ts";
import type { SetSummary } from "../../src/sets/set-lifecycle.ts";
import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { RelayWorld, signInAgent, type TestOwner } from "./support/relay-world.ts";
import { waitFor } from "./support/wait-for.ts";

const CODEX = "https://codex.agent.localhost/client";
const MINUTE_MS = 60_000;
const DAY_MS = 86_400_000;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const listSets = (owner: TestOwner) => world.callObject<string[]>("OWNER", owner.identity.subject, "listAgentSets");
const findSummary = (owner: TestOwner, id: string) => world.callObject<SetSummary | null>("AGENT_SET", id, "findSummary", owner.identity.subject);
const runAlarm = (id: string) => world.callObject("AGENT_SET", id, "testAlarm");
const disconnect = (owner: TestOwner, id: string) => world.callObject("AGENT_SET", id, "disconnect", owner.identity.subject);

async function signIn(names = ["Pixel"]) {
  const { owner, phones, agent, tokens } = await signInAgent(world, names);
  const [id] = await listSets(owner);
  return { owner, phones, agent, tokens, id };
}

test("a connection is listed from the first step of its sign-in, with when it signed in and was last used", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const agent = owner.createAgent(CLAUDE);
  const code = await agent.authorise(owner.cookie, [phone.id]);
  const [id] = await listSets(owner);
  const started = await findSummary(owner, id);
  assert.equal(started?.phase, "signing_in");
  assert.equal(started.signedInAtMs, null);

  const tokens = await agent.redeem(code);
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
  await agent.call(tokens, "pixel");
  const signedIn = await findSummary(owner, id);
  assert.equal(signedIn?.phase, "signed_in");
  assert.equal(signedIn.dayCalls?.count, 2);
  assert.ok(signedIn.signedInAtMs !== null && signedIn.lastUsedAtMs !== null && signedIn.lastUsedAtMs >= signedIn.signedInAtMs);
  await waitFor(async () => (await findSummary(owner, id))?.appName === "claude.agent.localhost", "the phone's name for the app reaches the record");
});

test("an abandoned sign-in ends by itself and signs its phone out", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const agent = owner.createAgent(CLAUDE);
  const code = await agent.authorise(owner.cookie, [phone.id]);
  const [id] = await listSets(owner);
  assert.equal(phone.connections.length, 1);

  await world.skipTime(21 * MINUTE_MS);
  await runAlarm(id);
  assert.deepEqual(await listSets(owner), []);
  await waitFor(() => phone.connections.length === 0, "the phone signs the unfinished connection out");
  await assert.rejects(agent.redeem(code));
});

test("signing in again keeps one connection for the app, and the phone keeps one too", async () => {
  const { owner, phones: [phone], agent, id } = await signIn();
  const [first] = phone.connections;
  await agent.signIn(owner.cookie, [phone.id]);
  assert.deepEqual(await listSets(owner), [id]);
  await waitFor(() => phone.connections.length === 1 && phone.connections[0].ref !== first.ref, "the first sign-in ends on the phone");
});

test("a connection whose every phone is signed out says so, keeps its date and goes after 30 days", async () => {
  const { owner, phones: [phone], agent, tokens, id } = await signIn();
  await world.skipTime(31 * DAY_MS);
  assert.equal((await agent.call(tokens, "pixel")).status, 401);
  await runAlarm(id);
  const signedOut = await findSummary(owner, id);
  assert.equal(signedOut?.phase, "signed_out");
  assert.ok(signedOut.signedInAtMs !== null);
  await waitFor(() => phone.connections.length === 0, "the phone signs the idle connection out");
  await world.skipTime(31 * DAY_MS);
  await runAlarm(id);
  assert.deepEqual(await listSets(owner), []);
});

for (const [object, method, when] of [
  ["PHONE", "queueEnding", "before"], ["PHONE", "queueEnding", "after"], ["OWNER", "deleteAgentSet", "before"], ["OWNER", "deleteAgentSet", "after"],
] as const) {
  test(`a relay stopped ${when} ${method} still finishes the disconnect`, async () => {
    const { owner, phones, agent, tokens, id } = await signIn(["Pixel", "Tablet"]);
    await world.stopOnce(object, method, when);
    await disconnect(owner, id);
    assert.equal(await world.countUnusedStops(), 0);
    assert.equal((await agent.call(tokens, "pixel")).status, 401);
    await runAlarm(id);
    assert.deepEqual(await listSets(owner), []);
    await waitFor(() => phones.every(({ connections }) => connections.length === 0), "both phones drop the agent");
    assert.equal(await disconnect(owner, id), null);
  });
}

test("a connection the phone ended while offline leaves the relay when the phone comes back, and the other phone stays", async () => {
  const { owner, phones: [pixel, tab], agent, tokens, id } = await signIn(["Pixel", "Tablet"]);
  await world.skipTime(MINUTE_MS);
  await pixel.goOffline();
  pixel.connections = [];
  await pixel.goOnline();
  await waitFor(async () => (await findSummary(owner, id))?.members.length === 1, "the relay drops the phone");
  assert.match(await (await agent.call(tokens, "tablet")).text(), /Hello from Tablet/);
  assert.equal(tab.connections.length, 1);
});

test("a phone asked to approve again keeps its place while its list lacks the connection, until that request runs out", async () => {
  const { owner, phones: [phone], agent, id } = await signIn();
  await world.skipTime(MINUTE_MS);
  phone.approval = "wait";
  await agent.startAuthorising(owner.cookie, [phone.id]);
  await phone.goOffline();
  phone.connections = [];
  await phone.goOnline();
  await waitFor(() => phone.requests.filter(({ path }) => path === "/health").length >= 2, "the phone is asked for its list");
  assert.equal((await findSummary(owner, id))?.members.length, 1);

  await phone.goOffline();
  await world.skipTime(16 * MINUTE_MS);
  await phone.goOnline();
  await waitFor(async () => (await listSets(owner)).length === 0, "the relay drops the connection the phone had ended");
});

test("a phone connects even when the relay can't ask for its list, and is asked again later", async () => {
  const { owner, phones: [phone], id } = await signIn();
  await world.skipTime(MINUTE_MS);
  await phone.goOffline();
  phone.connections = [];
  await world.stopOnce("OWNER", "listAgentSets", "before");
  await phone.goOnline();
  assert.equal(await world.countUnusedStops(), 0);
  assert.equal((await findSummary(owner, id))?.members.length, 1);

  await world.skipTime(2 * MINUTE_MS);
  await world.callObject("PHONE", phone.id, "testAlarm");
  await waitFor(async () => (await listSets(owner)).length === 0, "the relay drops the connection the phone had ended");
  const { connection_check_due: due } = await world.callObject<Record<string, unknown>>("PHONE", phone.id, "testRead");
  assert.equal(due, undefined);
});

test("a connection the relay can't read holds back no other connection, sign-in or phone", async () => {
  const { owner, phones: [phone], agent, id: unreadable } = await signIn();
  await world.callObject("AGENT_SET", unreadable, "testWrite", "set", "unreadable");
  const codex = owner.createAgent(CODEX);
  await codex.signIn(owner.cookie, [phone.id]);
  const again = await agent.signIn(owner.cookie, [phone.id]);
  assert.match(await (await agent.call(again, "pixel")).text(), /Hello from Pixel/);
  assert.equal((await listSets(owner)).length, 3);

  await world.skipTime(MINUTE_MS);
  await phone.goOffline();
  phone.connections = [];
  await phone.goOnline();
  await waitFor(async () => (await listSets(owner)).length === 1, "the relay drops the connections the phone had ended");
  assert.deepEqual(await listSets(owner), [unreadable]);

  await codex.signIn(owner.cookie, [phone.id]);
  await world.callObject("OWNER", owner.identity.subject, "removePhone", phone.id);
  assert.deepEqual(await listSets(owner), [unreadable]);
  await waitFor(() => phone.connections.length === 0, "the phone drops the agent the relay could read");
});

test("a phone's Tailscale connection and one the relay has no record of survive every reconnect", async () => {
  const { owner, phones: [phone], agent, tokens, id } = await signIn();
  const [known] = phone.connections;
  const unknown = ["Laptop over Tailscale", "Agent the relay lost"].map((name) => ({ ...known, ref: randomBytes(16).toString("hex"), name }));
  phone.connections = [known, ...unknown];
  for (let i = 0; i < 4; i++) {
    await world.skipTime(MINUTE_MS);
    await phone.goOffline();
    await phone.goOnline();
    assert.equal((await agent.call(tokens, "pixel")).status, 200);
  }
  assert.ok(phone.requests.filter(({ path }) => path === "/health").length >= 4);
  assert.deepEqual(phone.listNarrowKinds(), []);

  await disconnect(owner, id);
  await waitFor(() => phone.connections.length === unknown.length, "the phone drops the agent the owner disconnected");
  await phone.goOffline();
  await phone.goOnline();
  await phone.goOffline();
  await phone.goOnline();
  assert.deepEqual(phone.connections.map(({ ref }) => ref), unknown.map(({ ref }) => ref));
  assert.deepEqual(phone.listNarrowKinds(), ["revoke"]);
});

test("a phone that can't list its connections loses none", async () => {
  const { owner, phones: [phone], agent, tokens, id } = await signIn();
  await world.skipTime(MINUTE_MS);
  await phone.goOffline();
  phone.healthStatus = 500;
  await phone.goOnline();
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
  assert.equal((await findSummary(owner, id))?.members.length, 1);
});
