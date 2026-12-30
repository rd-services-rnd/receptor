import { test } from "node:test";
import assert from "node:assert/strict";
import { ids, OWNER, signedIn } from "../support/set-world.ts";

const [phoneId] = ids;
const OLD_REF = "a".repeat(32);
const NEW_REF = "b".repeat(32);

async function connectedPhone(count = 1) {
  const { PhoneDO, fixture } = await import("../support/durable-objects.ts");
  const world = await signedIn(count);
  const sent: { t: string; id: string; ref?: string }[] = [];
  const socket = { tags: ["phone", "device-set-v1"], readyState: WebSocket.OPEN, send: (text: string) => sent.push(JSON.parse(text)) };
  const phone = new PhoneDO(fixture({ id: phoneId, owner: OWNER }, [socket]).ctx, world.env);
  const [store] = world.stores.values();
  const signInAgain = async (ref: string) => {
    world.state.refs[phoneId] = ref;
    return world.exchange(await world.approveAll([phoneId]));
  };
  assert.equal((await signInAgain(OLD_REF)).status, 200);
  const readRef = () => store.rows.get("set")?.members.find((member: { phoneId: string }) => member.phoneId === phoneId)?.connectionRef;
  async function ask() {
    await phone.askForConnections();
    const { id } = sent.findLast((frame) => frame.t === "req")!;
    return async (body: object) => {
      const frames = [{ t: "head", id, status: 200, headers: {} }, { t: "chunk", id, data: JSON.stringify(body) }, { t: "end", id }];
      for (const frame of frames) await phone.webSocketMessage(socket as unknown as WebSocket, JSON.stringify(frame));
    };
  }
  const list = (...refs: string[]) => ({ ok: true, connections: refs.map((ref) => ({ ref })) });
  return { ...world, signInAgain, readRef, ask, list };
}

test("a phone's list removes only a connection the phone no longer has", async (t) => {
  t.mock.timers.enable({ apis: ["Date"], now: Date.now() });
  const { ask, list, readRef } = await connectedPhone();
  t.mock.timers.tick(1000);
  await (await ask())(list(NEW_REF, OLD_REF));
  assert.equal(readRef(), OLD_REF);
  await (await ask())({ ok: true });
  assert.equal(readRef(), OLD_REF);
  await (await ask())(list(NEW_REF));
  assert.equal(readRef(), undefined);
});

test("a list asked for before a sign-in finished can't remove the connection it made", async (t) => {
  t.mock.timers.enable({ apis: ["Date"], now: Date.now() });
  const { ask, list, readRef, signInAgain } = await connectedPhone();
  t.mock.timers.tick(1000);
  const answer = await ask();
  t.mock.timers.tick(20);
  assert.equal((await signInAgain(NEW_REF)).status, 200);
  await answer(list(OLD_REF));
  assert.equal(readRef(), NEW_REF);
});

test("a list that arrives while a sign-in is still open removes nothing", async (t) => {
  t.mock.timers.enable({ apis: ["Date"], now: Date.now() });
  const { ask, list, readRef, begin } = await connectedPhone();
  t.mock.timers.tick(1000);
  await begin([phoneId]);
  await (await ask())(list(NEW_REF));
  assert.equal(readRef(), OLD_REF);
});
