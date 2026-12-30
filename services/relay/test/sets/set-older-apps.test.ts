import { test } from "node:test";
import assert from "node:assert/strict";
import { SILENT_GRACE_MS, WAKE_TIMEOUT_MS, WakeKind } from "../../src/phone/push-token.ts";
import { isJsonObject } from "../../src/shared/logic.ts";
import { OLDER_ANDROIDS, OLDER_IPHONES } from "../support/older-apps.ts";
import { ids } from "../support/set-world.ts";
import { sleepingMember } from "../support/sleeping-member.ts";

type Member = Awaited<ReturnType<typeof sleepingMember>>;
const FRAMES = ["route", "owner", "req"];

const readTypes = (frames: unknown[]) => frames.map(frame => isJsonObject(frame) ? frame.t : null);

async function readAnswer(reply: Promise<Response>) {
  return (await (await reply).json()).result.structuredContent;
}

async function findStatus({ exec }: Member) {
  return (await readAnswer(exec("tablet", "receptor devices --json"))).devices[1].status;
}

async function serveThenLeave({ connectPhone, exec, clock, phoneObj }: Member, headers: Record<string, string>) {
  const { received, serverSocket } = await connectPhone({ ok: true }, headers);
  const pending = exec("tablet");
  await clock.advanceBy(100);
  assert.deepEqual(await (await pending).json(), { ok: true });
  assert.deepEqual(readTypes(received), FRAMES);
  serverSocket.readyState = WebSocket.CLOSED;
  await phoneObj.webSocketClose(serverSocket as never, 1000);
}

for (const { name, headers } of OLDER_IPHONES) {
  test(name + " gets the pushes and frames it always got, and is asleep between calls", async t => {
    const world = await sleepingMember(t);
    await serveThenLeave(world, headers);
    assert.equal(await findStatus(world), "asleep");
    const pending = world.exec("tablet");
    await world.clock.waitForTimer(WAKE_TIMEOUT_MS);
    const startMs = world.clock.nowMs;
    await world.clock.advanceBy(WAKE_TIMEOUT_MS);
    assert.equal((await readAnswer(pending)).reason, "wake_timeout");
    assert.deepEqual(world.pushes.map(({ wakeKind, sentAtMs, phoneId }) => [phoneId, wakeKind, sentAtMs - startMs]),
      [[ids[1], WakeKind.Background, 0], [ids[1], WakeKind.Alert, SILENT_GRACE_MS]]);
    await serveThenLeave(world, headers);
  });
}

for (const { name, headers, hasPushToken } of OLDER_ANDROIDS) {
  test(name + " gets the frames it always got, and is offline straight away between calls", async t => {
    const world = await sleepingMember(t, 900, hasPushToken);
    const android = { ...headers, "Receptor-Platform": "" };
    await serveThenLeave(world, android);
    assert.equal(await findStatus(world), "offline");
    assert.equal((await readAnswer(world.exec("tablet"))).reason, "device-offline");
    assert.deepEqual(world.pushes, []);
    await serveThenLeave(world, android);
  });
}
