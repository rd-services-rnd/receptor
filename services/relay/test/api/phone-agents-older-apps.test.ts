import assert from "node:assert/strict";
import { test } from "node:test";
import { isJsonObject } from "../../src/shared/logic.ts";
import { namespace } from "../support/gateway-world.ts";
import { OLDER_ANDROIDS, OLDER_IPHONES } from "../support/older-apps.ts";
import { listPhoneAgents, phoneAgentsWorld } from "../support/phone-agents-world.ts";
import { ids } from "../support/set-world.ts";
import { setupWakeWorld } from "../support/wake-world.ts";

for (const { name, headers, hasPushToken } of [...OLDER_IPHONES, ...OLDER_ANDROIDS]) {
  test("a new phone sees a phone on " + name + ", which is told nothing and isn't woken", async t => {
    const world = await phoneAgentsWorld();
    const { PHONE } = world.env;
    const wake = await setupWakeWorld({ phoneId: ids[1], sets: world.env, hasIosToken: hasPushToken });
    t.after(wake.restore);
    world.env.PHONE = namespace(id => id === ids[1] ? wake.phoneObj : PHONE.get(PHONE.idFromName(id))) as typeof PHONE;
    const { received, serverSocket } = await wake.connectPhone({ ok: true }, headers);
    const find = async () => (await (await listPhoneAgents(world)).json()).agents[0].phones[1];
    await wake.clock.settle();
    const { device, isThisPhone, isSignedOut, mayBeReplaced } = await find();
    assert.deepEqual({ device, isThisPhone, isSignedOut, mayBeReplaced }, { device: "tablet", isThisPhone: false, isSignedOut: false, mayBeReplaced: false });
    serverSocket.readyState = WebSocket.CLOSED;
    await wake.phoneObj.webSocketClose(serverSocket as never, 1000);
    assert.equal((await find()).mayBeReplaced, hasPushToken);
    assert.deepEqual(received.map(frame => isJsonObject(frame) && frame.t), ["route", "owner"]);
    assert.deepEqual(wake.pushes, []);
  });
}
