import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import type { CutOffReply, DisconnectAgentsReply, LinkPhoneReply, Overview, PauseReply, RenameAgentPhoneReply, UpdatePhoneReply } from "../../src/api/owner-api.ts";
import { CLAUDE, CONTROL } from "./support/hosts.ts";
import { RelayWorld, type TestOwner } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";
import { waitFor } from "./support/wait-for.ts";

const CODEX = "https://codex.agent.localhost/client";
const UNKNOWN_ID = "f".repeat(12);

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

async function send<T>(owner: TestOwner, path: string, body: object, status = 200): Promise<T> {
  const res = await owner.post(`/api/${path}`, body);
  const text = await res.text();
  assert.equal(res.status, status, text);
  return JSON.parse(text) as T;
}

const readOverview = async (owner: TestOwner) => await (await owner.get("/api/overview")).json() as Overview;

async function signIn(names = ["Pixel"], clients = [CLAUDE]) {
  const owner = world.createOwner();
  const phones: ScriptedPhone[] = [];
  for (const name of names) phones.push(await owner.addPhone(name));
  const agents = [];
  for (const client of clients) {
    const agent = owner.createAgent(client);
    agents.push({ agent, tokens: await agent.signIn(owner.cookie, phones.map(({ id }) => id)) });
  }
  const { agents: listed } = await readOverview(owner);
  return { owner, phones, agents, ids: clients.map((client) => listed.find(({ appHost }) => appHost === new URL(client).hostname)!.id) };
}

type SignedIn = Awaited<ReturnType<typeof signIn>>;

async function assertCutOff({ agents: [{ agent, tokens }] }: SignedIn): Promise<void> {
  assert.equal((await agent.call(tokens, "pixel")).status, 401);
}

const PHONE_STATES: [string, (phone: ScriptedPhone) => void | Promise<void>, string, boolean][] = [
  ["is online", () => undefined, "done", true],
  ["is offline", (phone) => phone.goOffline(), "offline", false],
  ["refuses", (phone) => { phone.narrowing = "refused"; }, "refused", false],
  ["never answers", (phone) => { phone.narrowing = "silent"; }, "no_answer", false],
];

for (const [state, prepare, result, isDropped] of PHONE_STATES) {
  test(`disconnecting an agent cuts it off at once and says so apart from a phone that ${state}`, async () => {
    const signedIn = await signIn();
    const { owner, phones: [phone], ids: [agentId] } = signedIn;
    await prepare(phone);
    const reply = await send<DisconnectAgentsReply>(owner, "agents/disconnect", { agentIds: [agentId] });
    assert.deepEqual(reply, { agents: [{ agentId, isFound: true, isCutOff: true, phones: [{ phoneId: phone.id, result }] }] });
    await assertCutOff(signedIn);
    const { agents, phones } = await readOverview(owner);
    assert.deepEqual(agents, []);
    assert.equal(phones[0].agentsToDrop, isDropped ? 0 : 1);
    assert.equal(phone.connections.length, isDropped ? 0 : 1);

    phone.narrowing = "applied";
    await phone.goOffline();
    await phone.goOnline();
    await waitFor(async () => phone.connections.length === 0 && (await readOverview(owner)).phones[0].agentsToDrop === 0, "the phone drops the agent when it next connects");
  });
}

test("pressing Disconnect twice, or in two tabs, cuts the agent off once and then says it was already gone", async () => {
  const { owner, phones: [phone], ids: [agentId] } = await signIn();
  await phone.goOffline();
  const press = () => send<DisconnectAgentsReply>(owner, "agents/disconnect", { agentIds: [agentId] });
  const outcomes = (await Promise.all([press(), press()])).map(({ agents: [outcome] }) => outcome);
  assert.ok(outcomes.some(({ isCutOff }) => isCutOff));
  assert.ok(outcomes.every(({ isFound, isCutOff }) => isFound === isCutOff));
  assert.deepEqual((await press()).agents, [{ agentId, isFound: false, isCutOff: false, phones: [] }]);
  await phone.goOnline();
  await waitFor(() => phone.connections.length === 0, "the phone drops the agent");
});

test("disconnecting another account's agent changes nothing and reads the same as one that never existed", async () => {
  const { phones: [phone], agents: [{ agent, tokens }], ids: [agentId] } = await signIn();
  const stranger = world.createOwner();
  const unknownId = "f".repeat(32);
  const { agents } = await send<DisconnectAgentsReply>(stranger, "agents/disconnect", { agentIds: [agentId, unknownId] });
  assert.deepEqual(agents, [agentId, unknownId].map((id) => ({ agentId: id, isFound: false, isCutOff: false, phones: [] })));
  for (const id of [agentId, unknownId]) {
    assert.deepEqual(await send(stranger, "agents/remove-phone", { agentId: id, phoneId: phone.id }, 404), { error: "unknown_agent" });
  }
  assert.match(await (await agent.call(tokens, "pixel")).text(), /Hello from Pixel/);
  assert.equal(phone.connections.length, 1);
});

test("several agents are disconnected at once, each with its own result, and the others stay", async () => {
  const { owner, phones: [pixel, tab], agents, ids } = await signIn(["Pixel", "Tablet"], [CLAUDE, CODEX, "https://cursor.agent.localhost/client"]);
  await tab.goOffline();
  const reply = await send<DisconnectAgentsReply>(owner, "agents/disconnect", { agentIds: ids.slice(0, 2) });
  assert.deepEqual(reply.agents.map(({ agentId, phones }) => [agentId, phones.map(({ result }) => result)]), ids.slice(0, 2).map((id) => [id, ["done", "offline"]]));
  assert.match(await (await agents[2].agent.call(agents[2].tokens, "pixel")).text(), /Hello from Pixel/);
  assert.equal(pixel.connections.length, 1);
});

test("a disconnect that stops before the phone hears of it still ends, and says the phone hasn't confirmed", async () => {
  const signedIn = await signIn();
  const { owner, phones: [phone], ids: [agentId] } = signedIn;
  await world.stopOnce("PHONE", "queueEnding", "before");
  const { agents: [outcome] } = await send<DisconnectAgentsReply>(owner, "agents/disconnect", { agentIds: [agentId] });
  assert.deepEqual(outcome, { agentId, isFound: true, isCutOff: true, phones: [{ phoneId: phone.id, result: "no_answer" }] });
  await assertCutOff(signedIn);
  const again = await send<DisconnectAgentsReply>(owner, "agents/disconnect", { agentIds: [agentId] });
  assert.deepEqual(again.agents[0].phones, [{ phoneId: phone.id, result: "done" }]);
  assert.equal(phone.connections.length, 0);
});

test("removing one phone from an agent leaves its other phones working, and a second press says it was already gone", async () => {
  const { owner, phones: [pixel, tab], agents: [{ agent, tokens }], ids: [agentId] } = await signIn(["Pixel", "Tablet"]);
  const remove = (status = 200) => send<CutOffReply>(owner, "agents/remove-phone", { agentId, phoneId: tab.id }, status);
  assert.deepEqual(await remove(), { isCutOff: true, phones: [{ phoneId: tab.id, result: "done" }] });
  assert.deepEqual(await remove(404), { error: "unknown_agent_phone" });
  assert.match(await (await agent.call(tokens, "pixel")).text(), /Hello from Pixel/);
  assert.equal(pixel.connections.length, 1);
  assert.equal(tab.connections.length, 0);
});

test("an agent's name for a phone changes, and a taken or unusable one is refused", async () => {
  const { owner, phones: [pixel], agents: [{ agent, tokens }], ids: [agentId] } = await signIn(["Pixel", "Tablet"]);
  const rename = (device: string) => send<RenameAgentPhoneReply>(owner, "agents/rename-phone", { agentId, phoneId: pixel.id, device });
  assert.deepEqual(await rename("tablet"), { kind: "refused", reason: "taken" });
  assert.deepEqual(await rename("Not usable!"), { kind: "refused", reason: "unusable" });
  assert.deepEqual(await rename("work"), { kind: "renamed" });
  assert.match(await (await agent.call(tokens, "work")).text(), /Hello from Pixel/);
  assert.deepEqual(await send(world.createOwner(), "agents/rename-phone", { agentId, phoneId: pixel.id, device: "mine" }, 404), { error: "unknown_agent" });
});

test("disconnecting a connection on the phone's own list ends that one only", async () => {
  const signedIn = await signIn();
  const { owner, phones: [phone] } = signedIn;
  const [known] = phone.connections;
  const other = { ...known, ref: randomBytes(16).toString("hex"), name: "Laptop over Tailscale" };
  phone.connections.push(other);
  assert.deepEqual((await send<CutOffReply>(owner, "phone/disconnect-connection", { phoneId: phone.id, ref: known.ref })).phones, [{ phoneId: phone.id, result: "done" }]);
  await assertCutOff(signedIn);
  assert.deepEqual(phone.connections, [other]);
  assert.deepEqual((await send<CutOffReply>(owner, "phone/disconnect-connection", { phoneId: phone.id, ref: other.ref })).phones, [{ phoneId: phone.id, result: "done" }]);
  assert.deepEqual(phone.connections, []);
});

for (const [state, prepare, result] of PHONE_STATES) {
  test(`disconnecting every agent on a phone that ${state} cuts them all off`, async () => {
    const signedIn = await signIn();
    const { owner, phones: [phone] } = signedIn;
    await prepare(phone);
    const reply = await send<CutOffReply>(owner, "phone/disconnect-all", { phoneId: phone.id });
    assert.deepEqual(reply, { isCutOff: true, phones: [{ phoneId: phone.id, result }] });
    await assertCutOff(signedIn);
  });

  test(`pausing a phone that ${state} says so`, async () => {
    const { owner, phones: [phone], ids: [agentId] } = await signIn();
    await prepare(phone);
    const reply = await send<PauseReply>(owner, "pause", { phoneId: phone.id, ref: phone.connections[0].ref });
    assert.deepEqual(reply, { phone: { phoneId: phone.id, result } });
    assert.equal(phone.connections[0].isPaused, result === "done");
    assert.equal((await readOverview(owner)).agents[0].id, agentId);
  });
}

test("pausing the whole phone reaches it as one command", async () => {
  const { owner, phones: [phone] } = await signIn();
  assert.deepEqual(await send<PauseReply>(owner, "pause", { phoneId: phone.id, ref: null }), { phone: { phoneId: phone.id, result: "done" } });
  assert.deepEqual(phone.listNarrowKinds(), ["pause"]);
});

test("a phone's name and its place in the list agents see are saved, and an empty name is refused", async () => {
  const { owner, phones: [phone] } = await signIn();
  assert.deepEqual(await send<UpdatePhoneReply>(owner, "phone/update", { phoneId: phone.id, name: " ", isOfferedToAgents: true }), { kind: "refused", reason: "unusable" });
  assert.deepEqual(await send<UpdatePhoneReply>(owner, "phone/update", { phoneId: phone.id, name: "Work phone", isOfferedToAgents: false }), { kind: "saved" });
  const [listed] = (await readOverview(owner)).phones;
  assert.equal(listed.name, "Work phone");
  assert.equal(listed.isOfferedToAgents, false);
});

test("a phone unlinked by a request that stopped half way is unlinked by the next one", async () => {
  const signedIn = await signIn();
  const { owner, phones: [phone] } = signedIn;
  await world.stopOnce("OWNER", "removePhone", "before");
  assert.equal((await owner.post("/api/phone/unlink", { phoneId: phone.id })).status, 500);
  assert.deepEqual(await send(owner, "phone/unlink", { phoneId: phone.id }), { isDone: true });
  assert.deepEqual((await readOverview(owner)).phones, []);
  await assertCutOff(signedIn);
  assert.equal(phone.ownerFrames.at(-1)?.linked, false);
});

test("a code from the phone links it, a used code is refused, and tries are limited", async () => {
  const first = world.createOwner();
  const phone = await first.addPhone("Pixel");
  const owner = world.createOwner();
  const createCode = async () => (await (await world.fetch(`${CONTROL}/v1/phone/link-code`, { method: "POST", headers: { Authorization: phone.authorization } })).json() as { code: string }).code;
  const link = (code: string) => send<LinkPhoneReply>(owner, "phone/link", { code, replacedPhoneId: null });
  const code = await createCode();
  assert.deepEqual(await link(code), { kind: "linked", phoneId: phone.id });
  assert.deepEqual((await readOverview(owner)).phones.map(({ id }) => id), [phone.id]);
  assert.deepEqual((await readOverview(first)).phones, []);
  for (let i = 0; i < 5; i++) assert.deepEqual(await link(code), { kind: "refused", reason: "code_unusable" });
  assert.deepEqual(await link(code), { kind: "refused", reason: "too_many_tries" });
});

test("clearing the history empties it", async () => {
  const { owner, phones: [phone] } = await signIn();
  await phone.goOffline();
  const readHistory = async () => (await (await owner.get(`/api/phone/history?phone=${phone.id}`)).json() as { records: unknown[] }).records.length;
  await waitFor(async () => await readHistory() > 0, "the socket's end is in the phone's history");
  assert.deepEqual(await send(owner, "phone/clear", { phoneId: phone.id, what: "history" }), { isDone: true });
  assert.equal(await readHistory(), 0);
});

const COMMANDS: [string, (phoneId: string) => object][] = [
  ["pause", (phoneId) => ({ phoneId, ref: null })], ["phone/disconnect-connection", (phoneId) => ({ phoneId, ref: "a1" })], ["phone/disconnect-all", (phoneId) => ({ phoneId })],
  ["phone/clear", (phoneId) => ({ phoneId, what: "history" })], ["phone/update", (phoneId) => ({ phoneId, name: "Mine", isOfferedToAgents: true })], ["phone/unlink", (phoneId) => ({ phoneId })],
];

test("every command rejects extra fields and needs the owner's own phone", async () => {
  const { owner, phones: [phone] } = await signIn();
  const other = world.createOwner();
  for (const [path, build] of COMMANDS) {
    const body = build(phone.id);
    assert.deepEqual(await send(other, path, body, 404), { error: "unknown_phone" }, path);
    assert.deepEqual(await send(owner, path, build(UNKNOWN_ID), 404), { error: "unknown_phone" }, path);
    assert.deepEqual(await send(owner, path, { ...body, extra: 1 }, 400), { error: "unreadable_request" }, path);
  }
  assert.deepEqual(phone.listNarrowKinds(), []);
  assert.equal((await readOverview(owner)).phones.length, 1);
});
