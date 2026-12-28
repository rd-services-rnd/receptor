import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath } from "../../src/api/owner-api.ts";
import { ids, signedIn } from "../support/set-world.ts";

const STUDIO = "000000000004";

async function openAddition(count = 1, phones = ids) {
  const world = await signedIn(count, 900, phones);
  const [agent] = world.stores.keys();
  const started = await world.get(ApiPath.AddAgentPhone, new URLSearchParams({ agent }));
  assert.equal(started.status, 303);
  const choice = started.headers.get("location")!;
  const add = async (chosen: string[]) => (await world.press(choice, "choose", chosen)).headers.get("location")!;
  return { ...world, agent, choice, add };
}

test("adding a phone needs a new approval and only the agent can open the new grant", async () => {
  const { get, exec, stores, frames, state, send, agent, choice, add, check } = await openAddition();
  const listTools = async () => (await (await send("tools/list")).json()).result.tools;
  const readInstructions = async () => (await (await send("server/discover")).json()).result.instructions;
  const initial = await listTools();
  const page = await (await get(choice)).text();
  assert.match(page, /<h1>Add a phone<\/h1>/);
  assert.doesNotMatch(page, /Work phone|Finish/);
  assert.equal(frames.length, 0);
  const waiting = await add([ids[1]]);
  assert.equal((await (await exec("tablet")).json()).result.isError, true);
  state.expires = 5;
  assert.deepEqual(await check(waiting), { kind: "moved", location: `/agents/${agent}` });
  assert.ok(!JSON.stringify([...stores.get(agent)!.rows]).includes("refresh-" + ids[1]));
  state.expires = 900;
  assert.equal(await (await exec("tablet")).text(), "phone response");
  assert.deepEqual(await listTools(), initial);
  assert.match(await readInstructions(), /Devices: work-phone, tablet\. /);
  assert.equal(frames.at(-1)!.frame.headers.authorization, "Bearer access-" + ids[1]);
  assert.equal(await (await exec("work-phone")).text(), "phone response");
});

test("adding two phones keeps the agent's token while its first phone is offline", async () => {
  const { exec, state, frames, add, press, choice, moveOn } = await openAddition(1, [...ids, STUDIO]);
  state.offline.add(ids[0]);
  assert.equal((await press(choice, "choose", [ids[1], ids[2]])).status, 400);
  const second = await moveOn(await add([ids[1], STUDIO]));
  await moveOn(second);
  assert.equal(await (await exec("tablet")).text(), "phone response");
  assert.equal(await (await exec("studio")).text(), "phone response");
  assert.ok(frames.every(({ id }) => id !== ids[0]));
});

test("removing a member ends a pending addition before the phone's code is redeemed", async () => {
  const { get, stores, frames, agent, add, moveOn } = await openAddition(2, [...ids, STUDIO]);
  const waiting = await add([STUDIO]);
  const removed = await get(ApiPath.RemoveAgentPhone, JSON.stringify({ agentId: agent, phoneId: ids[1] }));
  assert.equal(removed.status, 200);
  assert.equal((await get(await moveOn(waiting))).status, 400);
  assert.equal(frames.filter(({ frame }) => frame.path !== "/narrow").length, 1);
  assert.ok(!JSON.stringify([...stores.get(agent)!.rows]).includes("refresh-" + STUDIO));
});

test("the first call after joining carries a read made before the new phone joined", async () => {
  const { frames, exec, state, add, moveOn } = await openAddition();
  state.report = true;
  assert.equal(await (await exec("work-phone")).text(), "phone response");
  await moveOn(await add([ids[1]]));
  await (await exec("tablet")).text();
  assert.equal(frames.at(-1)!.frame.headers["x-receptor-read-on"], "work-phone");
});

test("cancelling returns to the agent and the outstanding request can't add the phone", async () => {
  const { get, frames, agent, add, press, moveOn } = await openAddition();
  const waiting = await add([ids[1]]);
  assert.match(await (await get(waiting)).text(), /value="cancel">Cancel/);
  const cancelled = await press(waiting, "cancel");
  assert.deepEqual([cancelled.status, cancelled.headers.get("location")], [303, `/agents/${agent}`]);
  assert.equal((await get(await moveOn(waiting))).status, 400);
  assert.equal(frames.length, 1);
});

test("an agent the owner doesn't have can't be given a phone", async () => {
  const { get, frames } = await openAddition();
  assert.equal((await get(ApiPath.AddAgentPhone, new URLSearchParams({ agent: "0".repeat(32) }))).status, 409);
  assert.equal(frames.length, 0);
});
