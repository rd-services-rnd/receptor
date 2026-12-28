import { CLAUDE } from "./support/hosts.ts";
import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Overview } from "../../src/api/owner-api.ts";
import { connectMcpClient } from "./support/mcp-client.ts";
import { RelayWorld, signInAgent, type TestOwner } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";
import { waitFor } from "./support/wait-for.ts";

const MINUTE_MS = 60_000;
const PHONE_TOKEN_MS = 15 * MINUTE_MS;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const countRequests = (phone: ScriptedPhone, path: string) => phone.requests.filter((request) => request.path.startsWith(path)).length;

async function readCallsToday(owner: TestOwner) {
  const { usage, agents } = await (await owner.get("/api/overview")).json() as Overview;
  return { account: usage.callsToday, agents: agents.map(({ callsToday }) => callsToday) };
}

test("signing in, connecting, listing the tools and calling once uses exactly one of the day's calls", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  phone.approval = "wait";
  const signingIn = owner.createAgent(CLAUDE).signIn(owner.cookie, [phone.id]);
  await waitFor(() => countRequests(phone, "/authorize/wait") >= 3, "the approval page checks the phone a few times");
  phone.approval = "approve";
  const client = await connectMcpClient(world, await signingIn);
  await client.ping();
  await client.listTools();
  assert.deepEqual(await readCallsToday(owner), { account: 0, agents: [0] });
  await client.callTool({ name: "exec", arguments: { device: "pixel", cmd: "pwd" } });
  assert.deepEqual(await readCallsToday(owner), { account: 1, agents: [1] });
});

test("a call that first renews the sign-in on the phone counts once", async () => {
  const { owner, phones: [phone], agent, tokens } = await signInAgent(world);
  await world.skipTime(PHONE_TOKEN_MS);
  const renewed = await (await agent.refresh(tokens)).json() as typeof tokens;
  const renewals = countRequests(phone, "/token");
  assert.equal((await agent.call(renewed, "pixel")).status, 200);
  assert.equal(countRequests(phone, "/token"), renewals + 1);
  assert.deepEqual(await readCallsToday(owner), { account: 1, agents: [1] });
});

test("a tool call the relay answers itself counts once, for the account and for the agent", async () => {
  const { owner, phones: [phone], agent, tokens } = await signInAgent(world);
  const callUnknownTool = async () => (await connectMcpClient(world, tokens)).callTool({ name: "erase", arguments: {} }).catch(() => null);
  const calls = [
    () => agent.call(tokens, "pixel", "receptor devices"),
    () => agent.call(tokens, "no-such-phone"),
    callUnknownTool,
    async () => { await phone.goOffline(); await agent.call(tokens, "pixel"); },
  ];
  for (const [at, call] of calls.entries()) {
    await call();
    assert.deepEqual(await readCallsToday(owner), { account: at + 1, agents: [at + 1] });
  }
});

test("a tool call refused over the limit counts for neither the account nor the agent", async () => {
  const { owner, agent, tokens } = await signInAgent(world);
  await world.callObject("OWNER", owner.identity.subject, "recordUsage", { requests: 500, bytes: 0, durationMs: 0 }, (await (await owner.get("/api/overview")).json() as Overview).atMs);
  assert.match(await (await agent.call(tokens, "pixel")).text(), /over_limit/);
  assert.deepEqual(await readCallsToday(owner), { account: 500, agents: [0] });
});

test("the owner's own commands from the dashboard use none of the day's calls", async () => {
  const { owner, phones: [phone] } = await signInAgent(world);
  assert.equal((await owner.post("/api/pause", { phoneId: phone.id, ref: null })).status, 200);
  assert.equal((await owner.post("/api/phone/disconnect-all", { phoneId: phone.id })).status, 200);
  assert.ok(phone.listNarrowKinds().length >= 2);
  assert.equal((await readCallsToday(owner)).account, 0);
});
