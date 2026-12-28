import assert from "node:assert/strict";
import { test } from "node:test";
import { PHONE_SILENCE_MS } from "../../src/gateway/gateway-forward.ts";
import { PHONE_ANSWER_TIMEOUT_MS } from "../../src/phone/phone-answer-check.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const command = JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "exec", arguments: { cmd: "receptor status" } } });

type World = Awaited<ReturnType<typeof setupWakeWorld>>;
type Frame = { t: string; id: string; path?: string };

function holdFrames(phone: Awaited<ReturnType<World["connectPhone"]>>): Frame[] {
  const held: Frame[] = [];
  phone.serverSocket.send = (data) => { held.push(JSON.parse(String(data)) as Frame); };
  return held;
}

function answer(world: World, socket: unknown, id: string, status: number): Promise<void> {
  const send = (frame: object) => world.phoneObj.webSocketMessage(socket as never, JSON.stringify(frame));
  return send({ t: "head", id, status, headers: { "content-type": "application/json" } }).then(() => send({ t: "end", id }));
}

test("a command to a phone that went silent ends without waiting for the reply deadline", async (t) => {
  const world = await setupWakeWorld({ hasIosToken: false });
  t.after(world.restore);
  const phone = await world.connectPhone();
  const held = holdFrames(phone);
  let status = 0;
  const pending = world.mcpRequest(command).then((res) => { status = res.status; return res; });
  await world.clock.advanceBy(PHONE_SILENCE_MS + PHONE_ANSWER_TIMEOUT_MS - 1);
  assert.equal(status, 0);
  assert.deepEqual(held.filter((frame) => frame.t === "req").map((frame) => frame.path), ["/mcp", "/health"]);
  await world.clock.advanceBy(1);
  assert.equal(status, 503);
  assert.match(await (await pending).text(), /disconnected before answering\. It may already have acted/);
  assert.deepEqual(phone.serverSocket.closed, [[4000, "silent"]]);
});

test("a slow command keeps waiting while the phone still answers", async (t) => {
  const world = await setupWakeWorld({ hasIosToken: false });
  t.after(world.restore);
  const phone = await world.connectPhone();
  const held = holdFrames(phone);
  let status = 0;
  const pending = world.mcpRequest(command).then((res) => { status = res.status; return res; });
  await world.clock.settle();
  const [{ id }] = held.splice(0);
  for (let round = 0; round < 6; round++) {
    await world.clock.advanceBy(PHONE_SILENCE_MS);
    const [check, ...others] = held.splice(0);
    assert.equal(check.path, "/health");
    assert.deepEqual(others, []);
    await answer(world, phone.serverSocket, check.id, 404);
    await world.clock.settle();
  }
  assert.equal(status, 0);
  await answer(world, phone.serverSocket, id, 200);
  assert.equal((await pending).status, 200);
  held.splice(0);
  await world.clock.advanceBy(10 * PHONE_SILENCE_MS);
  assert.deepEqual(held, []);
  assert.deepEqual(phone.serverSocket.closed, []);
});

test("two waiting commands share one check", async (t) => {
  const world = await setupWakeWorld({ hasIosToken: false });
  t.after(world.restore);
  const held = holdFrames(await world.connectPhone());
  const pending = [world.mcpRequest(command), world.mcpRequest(command)];
  await world.clock.advanceBy(PHONE_SILENCE_MS);
  assert.equal(held.filter((frame) => frame.path === "/health").length, 1);
  await world.clock.advanceBy(PHONE_ANSWER_TIMEOUT_MS);
  assert.deepEqual((await Promise.all(pending)).map((res) => res.status), [503, 503]);
});

test("a phone that reconnects during a check keeps its new socket", async (t) => {
  const world = await setupWakeWorld({ hasIosToken: false });
  t.after(world.restore);
  holdFrames(await world.connectPhone());
  const pending = world.mcpRequest(command);
  await world.clock.advanceBy(PHONE_SILENCE_MS + 1);
  const next = await world.connectPhone();
  assert.equal((await pending).status, 503);
  await world.clock.advanceBy(PHONE_ANSWER_TIMEOUT_MS);
  assert.deepEqual(next.serverSocket.closed, []);
  assert.equal((await world.mcpRequest(command)).status, 200);
});
