import { test } from "node:test";
import assert from "node:assert/strict";
import { sha256Hex } from "../../src/shared/logic.ts";
import { UNCOUNTED_PER_MINUTE, UncountedRequest } from "../../src/usage/uncounted-requests.ts";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { selfHosted } from "../support/gateway-world.ts";
import { ADDED_AT_MS, listPhoneAgents, PHONE_SECRET, phoneAgentsWorld, type World } from "../support/phone-agents-world.ts";
import { ids } from "../support/set-world.ts";

async function readAgents(world: World, id?: string) {
  const response = await listPhoneAgents(world, id);
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("cache-control"), "no-store");
  return (await response.json()).agents;
}

test("a phone sees each connected app, its phones and which one is itself", async () => {
  const world = await phoneAgentsWorld();
  const [agent, ...others] = await readAgents(world);
  assert.deepEqual(others, []);
  assert.equal(agent.appHost, "client.example");
  assert.equal(agent.state, "signed_in");
  assert.deepEqual(agent.phones.map(({ device, name, isThisPhone }) => [device, name, isThisPhone]), [["work-phone", "Work phone", false], ["tablet", "Tablet", false]]);
  assert.deepEqual((await readAgents(world, ids[1]))[0].phones.map(({ isThisPhone }) => isThisPhone), [false, true]);
});

test("only a silent phone of the same kind, last seen before this one was set up, may be the one it replaces", async () => {
  const world = await phoneAgentsWorld();
  const readHints = async () => (await readAgents(world))[0].phones.map(({ mayBeReplaced }) => mayBeReplaced);
  world.state.lastSeenMs = ADDED_AT_MS - 1;
  assert.deepEqual(await readHints(), [false, false]);
  world.state.offline = new Set(ids);
  assert.deepEqual(await readHints(), [false, true]);
  world.state.lastSeenMs = ADDED_AT_MS;
  assert.deepEqual(await readHints(), [false, false]);
  world.state.lastSeenMs = null;
  assert.deepEqual(await readHints(), [false, false]);
});

test("an app whose every phone left the account is signed out", async () => {
  const world = await phoneAgentsWorld();
  const [agent] = await readAgents(world);
  const owner = world.env.OWNER.get("user_owner1");
  owner.listPhones = () => [ids[2]];
  const [left] = await readAgents(world);
  assert.equal(left.id, agent.id);
  assert.equal(left.state, "signed_out");
  assert.deepEqual(left.phones.map(({ isSignedOut }) => isSignedOut), [true, true]);
});

test("an app that is still connecting isn't listed", async () => {
  const world = await phoneAgentsWorld();
  await world.begin();
  assert.equal((await readAgents(world)).length, 1);
});

test("a wrong secret, a phone with no account and a closed account learn nothing", async () => {
  const world = await phoneAgentsWorld();
  assert.equal((await listPhoneAgents(world, ids[2], "b".repeat(64))).status, 401);
  world.me.accountId = null;
  const unlinked = await listPhoneAgents(world);
  assert.equal(unlinked.status, 403);
  assert.deepEqual(await unlinked.json(), { error: "not_linked" });
  world.me.accountId = "user_owner2";
  assert.deepEqual(await readAgents(world), []);
  world.env.OWNER.get("user_owner2").isBlocked = () => true;
  assert.equal((await listPhoneAgents(world)).status, 403);
});

test("an account that lists another account's app sees nothing of it", async () => {
  const world = await phoneAgentsWorld();
  const listed = world.env.OWNER.get("user_owner1").listAgentSets();
  assert.equal(listed.length, 1);
  assert.equal((await readAgents(world)).length, 1);
  world.me.accountId = "user_owner2";
  world.env.OWNER.get("user_owner2").listAgentSets = () => listed;
  assert.deepEqual(await readAgents(world), []);
});

test("asking again and again is refused for a minute", async () => {
  const world = await phoneAgentsWorld();
  const answers = await Promise.all(Array.from({ length: UNCOUNTED_PER_MINUTE[UncountedRequest.OwnerRead] + 1 }, () => listPhoneAgents(world)));
  assert.deepEqual(answers.slice(0, -1).filter(({ status }) => status !== 200), []);
  assert.equal(answers.at(-1)!.status, 429);
  assert.equal(answers.at(-1)!.headers.get("retry-after"), "60");
  assert.deepEqual(await answers.at(-1)!.json(), { error: "try_later" });
});

test("a relay without accounts or without connected apps has no list", async () => {
  const world = await phoneAgentsWorld();
  const ask = (settings: Record<string, unknown>) => listPhoneAgents({ env: { ...world.env, OWNER_AUTH: "clerk", ...settings } }, ids[2], PHONE_SECRET, selfHosted);
  assert.equal((await ask({})).status, 200);
  for (const missing of [{ OWNER_AUTH: "none" }, { DEVICE_SET_KEY: undefined }, { GATEWAY_ROUTE_KEY: undefined }]) {
    const answer = await ask(missing);
    assert.equal(answer.status, 404);
    assert.equal(await answer.text(), "Not found");
  }
});

test("a phone tells only the holder of its secret who owns it and when it was added", async () => {
  const auth = { secretHash: await sha256Hex(PHONE_SECRET), created: ADDED_AT_MS };
  const linked = new PhoneDO(fixture({ id: ids[0], auth, owner: "user_owner1", seen: { platform: "ios", lastSeenMs: 1 } }).ctx, {} as never);
  assert.equal(await linked.findEnrolled("b".repeat(64)), null);
  assert.deepEqual(await linked.findEnrolled(PHONE_SECRET), { accountId: "user_owner1", addedAtMs: ADDED_AT_MS, platform: "ios" });
  const unlinked = new PhoneDO(fixture({ id: ids[0], auth }).ctx, {} as never);
  assert.deepEqual(await unlinked.findEnrolled(PHONE_SECRET), { accountId: null, addedAtMs: ADDED_AT_MS });
});
