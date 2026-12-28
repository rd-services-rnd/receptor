import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import type { Overview, PhoneActivityReply, PhoneConnectionsReply } from "../../src/api/owner-api.ts";
import { readTestClockMs } from "./support/clock.ts";
import { CLAUDE, GATEWAY } from "./support/hosts.ts";
import { RelayWorld, signInAgent, type TestOwner } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";

const MINUTE_MS = 60_000;
const DAY_MS = 86_400_000;
const FREE_CALLS_A_DAY = 500;
const READS_A_MINUTE = 120;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

async function readJson<T>(owner: TestOwner, path: string, status = 200): Promise<T> {
  const res = await owner.get(path);
  assert.equal(res.status, status);
  assert.equal(res.headers.get("cache-control"), "no-store");
  return await res.json() as T;
}

const readOverview = (owner: TestOwner) => readJson<Overview>(owner, "/api/overview");
const readConnections = (owner: TestOwner, { id }: ScriptedPhone) => readJson<PhoneConnectionsReply>(owner, `/api/phone/connections?phone=${id}`);
const readActivity = (owner: TestOwner, { id }: ScriptedPhone, query = "") => readJson<PhoneActivityReply>(owner, `/api/phone/activity?phone=${id}${query}`);
const use = (owner: TestOwner, requests: number, nowMs: number) =>
  world.callObject("OWNER", owner.identity.subject, "recordUsage", { requests, bytes: 0, durationMs: 0 }, nowMs);

test("an agent connection that can't be read is left out, and everything else is still shown", async () => {
  const { owner, phones: [phone] } = await signInAgent(world);
  await owner.createAgent("https://codex.agent.localhost/client").signIn(owner.cookie, [phone.id]);
  const claude = (await readOverview(owner)).agents.find(({ appHost }) => appHost === "claude.agent.localhost")!;
  await world.callObject("AGENT_SET", claude.id, "testWrite", "set", "unreadable");
  const overview = await readOverview(owner);
  assert.deepEqual(overview.agents.map(({ appHost }) => appHost), ["codex.agent.localhost"]);
  assert.deepEqual(overview.phones.map(({ id }) => id), [phone.id]);
  const read = await readConnections(owner, phone);
  assert.ok(read.kind === "read");
  assert.deepEqual(read.connections.map(({ agentId }) => agentId === null), phone.connections.map(({ ref }) => ref !== phone.connections[1].ref));
});

async function removeFromAccountOnly(owner: TestOwner, phone: ScriptedPhone, staying: ScriptedPhone[]): Promise<void> {
  await world.callObject("PHONE", phone.id, "releaseOwner", owner.identity.subject);
  await world.callObject("OWNER", owner.identity.subject, "testWrite", "phones", staying.map(({ id }) => id));
}

test("a phone the account no longer lists reads as signed out, and its agent can be removed", async () => {
  const { owner, phones: [pixel, tablet] } = await signInAgent(world, ["Pixel", "Tablet"]);
  await removeFromAccountOnly(owner, pixel, [tablet]);
  const [first] = (await readOverview(owner)).agents;
  assert.equal(first.state, "signed_in");
  assert.deepEqual(first.phones.map(({ isSignedOut }) => isSignedOut), [true, false]);
  await removeFromAccountOnly(owner, tablet, []);
  const [last] = (await readOverview(owner)).agents;
  assert.equal(last.state, "signed_out");
  assert.deepEqual(last.phones.map(({ isSignedOut }) => isSignedOut), [true, true]);
  const res = await owner.post("/api/agents/disconnect", { agentIds: [last.id] });
  assert.equal(res.status, 200);
  assert.deepEqual((await readOverview(owner)).agents, []);
});

test("the overview lists every phone and agent, and today's calls against the limit with its reset time", async () => {
  const { owner, phones: [pixel, tab], agent, tokens } = await signInAgent(world, ["Pixel", "Tablet"]);
  await agent.call(tokens, "pixel");
  await tab.goOffline();
  const overview = await readOverview(owner);
  assert.equal(overview.accountLabel, owner.identity.email);
  assert.equal(overview.receptorAddress, `${GATEWAY}/mcp`);
  assert.deepEqual(overview.phones.map(({ id, name, platform, isConnected, isOfferedToAgents, agentsToDrop }) => ({ id, name, platform, isConnected, isOfferedToAgents, agentsToDrop })), [
    { id: pixel.id, name: "Pixel", platform: "android", isConnected: true, isOfferedToAgents: true, agentsToDrop: 0 },
    { id: tab.id, name: "Tablet", platform: "android", isConnected: false, isOfferedToAgents: true, agentsToDrop: 0 },
  ]);
  const [listed] = overview.agents;
  assert.equal(overview.agents.length, 1);
  assert.equal(listed.appHost, "claude.agent.localhost");
  assert.equal(listed.state, "signed_in");
  assert.equal(listed.callsToday, 1);
  assert.deepEqual(listed.phones, [{ phoneId: pixel.id, device: "pixel", isSignedOut: false }, { phoneId: tab.id, device: "tablet", isSignedOut: false }]);
  assert.deepEqual(listed.endingPhoneIds, []);
  assert.deepEqual(overview.usage.limits, { callsPerDay: FREE_CALLS_A_DAY, bytesPerMonth: 1_000_000_000 });
  assert.ok(overview.usage.callsToday >= 1);
  const untilReset = overview.usage.callsResetAtMs - overview.atMs;
  assert.ok(untilReset > 0 && untilReset <= DAY_MS);
  assert.equal(new Date(overview.usage.callsResetAtMs).toISOString().slice(11), "00:00:00.000Z");
});

test("the overview shows an unfinished sign-in with when it ends, and a phone that still has to drop an agent", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  await owner.createAgent(CLAUDE).authorise(owner.cookie, [phone.id]);
  const [started] = (await readOverview(owner)).agents;
  assert.equal(started.state, "signing_in");
  assert.ok(started.signInEndsAtMs !== null);
  await phone.goOffline();
  await world.callObject("AGENT_SET", started.id, "disconnect", owner.identity.subject);
  const { agents, phones } = await readOverview(owner);
  assert.deepEqual(agents, []);
  assert.equal(phones[0].agentsToDrop, 1);
});

test("a phone's own list names the agent the relay knows, and leaves a connection it doesn't know alone", async () => {
  const { owner, phones: [phone] } = await signInAgent(world);
  const tailscale = { ...phone.connections[0], ref: randomBytes(16).toString("hex"), name: "Laptop over Tailscale", signIn: { state: "unknown", reason: null, refreshExpiresMs: null, lastRefreshMs: null } };
  phone.connections.push(tailscale);
  const reply = await readConnections(owner, phone);
  assert.equal(reply.kind, "read");
  const [{ id }] = (await readOverview(owner)).agents;
  assert.deepEqual(reply.connections.map(({ ref, agentId }) => ({ ref, agentId })), [{ ref: phone.connections[0].ref, agentId: id }, { ref: tailscale.ref, agentId: null }]);
  assert.equal(reply.connections[1].signIn.state, "unknown");
  assert.deepEqual(phone.listNarrowKinds(), []);
});

test("Activity comes a page at a time, with entries that share only their action and time", async () => {
  const { owner, phones: [phone] } = await signInAgent(world);
  phone.activity = [
    { type: "detail", seq: 3, ts: 30, action: "exec", connection: "Claude", detail: "pwd", outcome: "ok" },
    { type: "connection", seq: 2, ts: 20, action: "exec", connection: "Claude" },
    { type: "time", seq: 1, ts: 10, action: "risk.on" },
  ];
  const first = await readActivity(owner, phone, "&limit=2");
  assert.equal(first.kind, "read");
  assert.equal(first.hasMore, true);
  assert.deepEqual(first.entries, [
    { seq: 3, ts: 30, action: "exec", connection: "Claude", detail: "pwd", outcome: "ok" },
    { seq: 2, ts: 20, action: "exec", connection: "Claude", detail: null, outcome: null },
  ]);
  const rest = await readActivity(owner, phone, "&before=2");
  assert.equal(rest.kind, "read");
  assert.deepEqual(rest.entries, [{ seq: 1, ts: 10, action: "risk.on", connection: null, detail: null, outcome: null }]);
  assert.equal(rest.hasMore, false);
});

test("dashboard reads never count as agent calls or data, and work when the account is over its limit", async () => {
  const { owner, phones: [phone], agent, tokens } = await signInAgent(world);
  const { usage, atMs } = await readOverview(owner);
  for (let i = 0; i < 5; i++) {
    assert.equal((await readConnections(owner, phone)).kind, "read");
    assert.equal((await readActivity(owner, phone)).kind, "read");
  }
  assert.deepEqual((await readOverview(owner)).usage, usage);

  await use(owner, FREE_CALLS_A_DAY, atMs);
  assert.match(await (await agent.call(tokens, "pixel")).text(), /over_limit/);
  assert.equal((await readConnections(owner, phone)).kind, "read");
  assert.equal((await readActivity(owner, phone)).kind, "read");
});

test("dashboard reads have their own limit, which leaves agents working", async () => {
  const { owner, phones: [phone], agent, tokens } = await signInAgent(world);
  await readConnections(owner, phone);
  await Promise.all(Array.from({ length: READS_A_MINUTE }, () => world.callObject("OWNER", owner.identity.subject, "admitUncounted", "owner-read", readTestClockMs())));
  assert.deepEqual(await readConnections(owner, phone), { kind: "failed", reason: "too_many_reads" });
  assert.equal((await agent.call(tokens, "pixel")).status, 200);
  assert.equal((await readOverview(owner)).phones.length, 1);
  await world.skipTime(MINUTE_MS + 1000);
  assert.equal((await readConnections(owner, phone)).kind, "read");
});

test("a phone that can't answer says why, and stays on the account", async () => {
  const { owner, phones: [phone] } = await signInAgent(world);
  for (const [status, reason] of [[403, "private"], [404, "needs_update"], [500, "unreadable"]] as const) {
    phone.healthStatus = status;
    assert.deepEqual(await readConnections(owner, phone), { kind: "failed", reason });
  }
  await phone.goOffline();
  const asked = phone.requests.length;
  assert.deepEqual(await readConnections(owner, phone), { kind: "failed", reason: "offline" });
  assert.equal(phone.requests.length, asked);
  assert.equal((await readOverview(owner)).phones.length, 1);
});

test("a phone that sends no connection list, as the iPhone app does, needs an update", async () => {
  const { owner, phones: [phone] } = await signInAgent(world);
  phone.connections = undefined as never;
  assert.deepEqual(await readConnections(owner, phone), { kind: "failed", reason: "needs_update" });
});

test("reading every page of the dashboard sends no command to a phone and changes no record", async () => {
  const { owner, phones: [phone, tab] } = await signInAgent(world, ["Pixel", "Tablet"]);
  await tab.goOffline();
  const listRecords = async () => {
    const { phones, agents, usage } = await readOverview(owner);
    return { phones: phones.map(({ lastSeenAtMs: _lastSeenAtMs, ...phone }) => phone), agents, usage };
  };
  const before = await listRecords();
  for (const path of ["connections", "activity", "history"]) for (const { id } of [phone, tab]) await readJson(owner, `/api/phone/${path}?phone=${id}`);
  assert.deepEqual(await listRecords(), before);
  assert.deepEqual(phone.listNarrowKinds(), []);
});

test("another owner's phone is unknown, and a signed-out browser is told to sign in", async () => {
  const { phones: [phone] } = await signInAgent(world);
  const other = world.createOwner();
  for (const path of ["connections", "activity", "history"]) {
    assert.deepEqual(await readJson(other, `/api/phone/${path}?phone=${phone.id}`, 404), { error: "unknown_phone" });
    assert.deepEqual(await readJson(other, `/api/phone/${path}`, 400), { error: "unreadable_request" });
    assert.deepEqual(await readJson(other, `/api/phone/${path}?phone=${phone.id}&more=1`, 400), { error: "unreadable_request" });
  }
  const res = await world.fetch(`${GATEWAY}/api/overview`);
  assert.equal(res.status, 401);
  assert.deepEqual(await res.json(), { error: "sign_in_required" });
});
