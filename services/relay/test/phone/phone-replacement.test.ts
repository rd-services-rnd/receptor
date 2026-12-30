import assert from "node:assert/strict";
import { test } from "node:test";
import { GATEWAY_REQUEST_TAG } from "../../src/gateway/gateway-frame.ts";
import { GATEWAY_REPLY_TIMEOUT_MS } from "../../src/gateway/gateway-forward.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

const command = JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "exec", arguments: { cmd: "receptor status" } } });

for (const started of [false, true]) {
  test("replacement fails a command " + (started ? "already sent" : "still being sent") + " without waiting for close or replaying it", async (t) => {
    const world = await setupWakeWorld({ hasIosToken: false });
    t.after(world.restore);
    const old = await world.connectPhone();
    const receive = world.phoneObj.webSocketMessage.bind(world.phoneObj);
    const delayed: (() => Promise<void>)[] = [];
    world.phoneObj.webSocketMessage = async (socket, frame) => {
      if (!started) delayed.push(() => receive(socket, frame));
      else await receive(socket, frame);
    };
    let sends = 0;
    old.serverSocket.send = () => { sends++; };
    let done = false;
    const pending = world.mcpRequest(command).then(res => { done = true; return res; });
    await world.clock.settle();
    assert.equal(sends > 0, started);
    assert.equal(done, false);
    assert.ok(world.sockets.some(ws => ws.tags?.includes(GATEWAY_REQUEST_TAG)));
    const next = await world.connectPhone();
    await world.clock.settle();
    if (!done) {
      await world.clock.advanceBy(GATEWAY_REPLY_TIMEOUT_MS);
      assert.fail("still pending until the gateway deadline, status " + (await pending).status);
    }
    const res = await pending;
    assert.equal(res.status, 503);
    assert.match(await res.text(), started ? /disconnected before answering\. It may already have acted/ : /^The phone is offline/);
    for (const deliver of delayed) await deliver();
    await world.clock.settle();
    assert.equal(next.received.some(frame => (frame as { t: string }).t === "req"), false);
  });
}

test("a delayed close and error cannot interrupt a command on the replacement", async (t) => {
  const world = await setupWakeWorld({ hasIosToken: false });
  t.after(world.restore);
  const old = await world.connectPhone();
  const next = await world.connectPhone();
  world.sockets.splice(world.sockets.indexOf(old.serverSocket), 1);
  const send = next.serverSocket.send.bind(next.serverSocket);
  const delayed: (() => void)[] = [];
  next.serverSocket.send = data => delayed.push(() => send(data));
  const pending = world.mcpRequest(command);
  await world.clock.settle();
  assert.ok(delayed.length > 0);
  await world.phoneObj.webSocketClose(old.serverSocket as never);
  await world.phoneObj.webSocketError(old.serverSocket as never);
  for (const deliver of delayed) deliver();
  assert.equal((await pending).status, 200);
});
