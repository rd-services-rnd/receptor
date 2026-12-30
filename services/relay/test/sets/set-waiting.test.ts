import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { ApiPath } from "../../src/api/owner-api.ts";
import { linkAccountPhone } from "../../src/owner/owner-phone.ts";
import { listPhoneAgents, phoneAgentsWorld } from "../support/phone-agents-world.ts";
import { ids, OWNER } from "../support/set-world.ts";

const [OLD, OTHER, NEW] = ids;
const DAY_MS = 86_400_000;

async function waitingWorld(phones = [OLD, OTHER], approved = 1) {
  const world = await phoneAgentsWorld(phones, approved);
  const { env, exchange, tokens } = world;
  const { PHONE } = env;
  env.PHONE = {
    ...PHONE,
    get: (id: string) => Object.assign(PHONE.get(id), { supportsDeviceSets: () => true, releaseOwnerToReplacement: () => true, linkOwner: () => ({ kind: "linked", previous: null }) }),
  };
  const [agentId] = world.stores.keys();
  const set = env.AGENT_SET.get(agentId);
  const refresh = async (refresh_token = tokens.refresh_token) => {
    const response = await exchange("", { grant_type: "refresh_token", refresh_token });
    return { status: response.status, pair: await response.json() };
  };
  const call = async (device = "work-phone", token = tokens.access_token) => {
    const response = await world.exec(device, "receptor status", { Authorization: "Bearer " + token });
    if (response.status !== 200) return response.status;
    const text = await response.text();
    return text.startsWith("{") ? JSON.parse(text).result : text;
  };
  const replace = (joinsAgents = true) => linkAccountPhone(env, OWNER, NEW, { kind: "replace", phoneId: OLD }, joinsAgents);
  const list = async () => (await (await listPhoneAgents(world, NEW)).json()).agents;
  return { ...world, agentId, set, refresh, call, replace, list };
}

function moveClock(t: TestContext) {
  const start = Date.now();
  let elapsedMs = 0;
  t.mock.method(Date, "now", () => start + elapsedMs);
  return (byMs: number) => { elapsedMs += byMs; };
}

test("a connection whose only phone was replaced waits, and reaches nothing", async () => {
  const world = await waitingWorld();
  assert.equal((await world.replace()).kind, "linked");
  assert.deepEqual((await world.list()).map(({ id, state, phones }) => ({ id, state, phones })), [{ id: world.agentId, state: "signed_in", phones: [] }]);
  assert.deepEqual(world.endings, [{ id: OLD, ref: "agent" + OLD, kind: "revoke" }]);
  world.frames.length = 0;
  for (const device of ["work-phone", "tablet", OLD, NEW, ""]) {
    const answer = await world.call(device);
    assert.equal(answer.isError, true);
    assert.match(answer.content[0].text, /^No phone is connected yet\./);
  }
  const named = await world.mcp(JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "list_phones", arguments: {} } }), {}, undefined, undefined, "/mcp/tools");
  assert.doesNotMatch(await named.text(), /work-phone|tablet/);
  assert.deepEqual(world.frames, []);
});

test("the AI app keeps its place while the connection waits", async () => {
  const world = await waitingWorld();
  await world.replace();
  const { status, pair } = await world.refresh();
  assert.equal(status, 200);
  const headers = { Authorization: "Bearer " + pair.access_token };
  assert.match((await (await world.send("initialize", {}, headers)).json()).result.instructions, /^No phone is connected yet\./);
  assert.ok((await (await world.send("tools/list", {}, headers)).json()).result.tools.length > 0);
  assert.equal((await world.call("work-phone", pair.access_token)).isError, true);
});

test("adding a phone ends the wait", async (t) => {
  const pass = moveClock(t);
  const world = await waitingWorld();
  await world.replace();
  const started = await world.get(ApiPath.AddAgentPhone, new URLSearchParams({ agent: world.agentId }));
  const picked = await world.press(started.headers.get("location")!, "choose", [NEW]);
  await world.moveOn(picked.headers.get("location")!);
  const [{ state, phones }] = await world.list();
  assert.deepEqual([state, phones.map(({ isThisPhone }) => isThisPhone)], ["signed_in", [true]]);
  pass(DAY_MS);
  await world.set.alarm();
  const { pair } = await world.refresh();
  assert.equal((await world.call(phones[0].device, pair.access_token)), "phone response");
});

test("signing in again from the AI app joins the waiting connection", async () => {
  const world = await waitingWorld();
  await world.replace();
  const response = await world.exchange(await world.approveAll([NEW]));
  const pair = await response.json();
  const agents = await world.list();
  assert.deepEqual(agents.map(({ id, state }) => [id, state]), [[world.agentId, "signed_in"]]);
  assert.equal(await world.call(agents[0].phones[0].device, pair.access_token), "phone response");
  assert.equal(await world.call("work-phone"), 401);
});

test("the wait ends after a day, however often the AI app renews its sign-in", async (t) => {
  const pass = moveClock(t);
  const world = await waitingWorld();
  await world.replace();
  pass(DAY_MS - 60_000);
  const { status, pair } = await world.refresh();
  assert.equal(status, 200);
  await world.set.alarm();
  assert.equal((await world.list()).length, 1);
  pass(60_000);
  await world.set.alarm();
  assert.deepEqual(await world.list(), []);
  assert.equal(await world.call("work-phone", pair.access_token), 401);
  assert.equal((await world.refresh(pair.refresh_token)).status, 400);
});

test("the owner can disconnect it while it waits", async () => {
  const world = await waitingWorld();
  await world.replace();
  const response = await world.get(ApiPath.DisconnectAgents, JSON.stringify({ agentIds: [world.agentId] }));
  assert.equal(response.status, 200);
  assert.deepEqual(await world.list(), []);
  assert.equal(await world.call(), 401);
  assert.equal((await world.refresh()).status, 400);
});

test("a sign-in used twice ends a waiting connection", async (t) => {
  const pass = moveClock(t);
  const world = await waitingWorld();
  await world.replace();
  const { pair } = await world.refresh();
  pass(DAY_MS / 2);
  assert.equal((await world.refresh()).status, 400);
  assert.equal((await world.refresh(pair.refresh_token)).status, 400);
  assert.deepEqual(await world.list(), []);
});

test("nothing waits when another phone is left, or when the phone was only removed", async () => {
  const shared = await waitingWorld(ids.slice(0, 2), 2);
  await shared.replace();
  assert.deepEqual((await shared.list())[0].phones.map(({ device }) => device), ["tablet"]);
  const single = await waitingWorld();
  await single.env.OWNER.get(OWNER).removePhone(OLD);
  assert.deepEqual(await single.list(), []);
  assert.equal(await single.call(), 401);
});

test("a connection that was already signed out isn't kept", async () => {
  const world = await waitingWorld();
  world.state.status = 401;
  await world.call();
  assert.equal((await world.list())[0].state, "signed_out");
  await world.replace();
  assert.deepEqual(await world.list(), []);
});

test("an app that can't add itself ends the connection, as it did before", async () => {
  const world = await waitingWorld();
  assert.equal((await world.replace(false)).kind, "linked");
  assert.deepEqual(await world.list(), []);
  assert.equal(await world.call(), 401);
  assert.equal((await world.refresh()).status, 400);
});
