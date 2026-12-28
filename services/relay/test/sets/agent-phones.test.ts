import { isSignedBy, makeNarrowTestKeys } from "../support/narrow-keys.ts";
import { buildNarrowStatement, NarrowKind } from "../../src/owner/narrow-command.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath } from "../../src/api/owner-api.ts";
import { checkoutPhone } from "../support/agent-sign-in.ts";
import { ids, OWNER, signedIn } from "../support/set-world.ts";

test("the owner can rename or remove a phone of an agent, and removing the last one ends its sign-in", async () => {
  const { get, exec, stores, send } = await signedIn();
  const [agentId] = stores.keys();
  const rename = (device: string) => get(ApiPath.RenameAgentPhone, JSON.stringify({ agentId, phoneId: ids[0], device }));
  const remove = (phoneId: string) => get(ApiPath.RemoveAgentPhone, JSON.stringify({ agentId, phoneId }));
  for (const [name, reason] of [["all", "unusable"], ["Bad name", "unusable"], ["tablet", "taken"]]) assert.deepEqual(await (await rename(name)).json(), { kind: "refused", reason }, name);
  assert.deepEqual(await (await rename("main")).json(), { kind: "renamed" });
  assert.equal((await (await exec("work-phone")).json()).result.isError, true);
  assert.equal(await (await exec("main")).text(), "phone response");
  assert.equal((await remove(ids[0])).status, 200);
  assert.equal(await (await exec("tablet")).text(), "phone response");
  assert.equal((await remove(ids[1])).status, 200);
  assert.equal((await send("ping")).status, 401);
});

test("a phone the owner stops offering keeps its agents, and new sign-ins list it under More phones by its new name", async () => {
  const { get, exec, start } = await signedIn();
  const hide = JSON.stringify({ phoneId: ids[0], name: "Kitchen", isOfferedToAgents: false });
  assert.deepEqual(await (await get(ApiPath.UpdatePhone, hide)).json(), { kind: "saved" });
  assert.equal(await (await exec("work-phone")).text(), "phone response");
  assert.match(await (await get(start)).text(), /Tablet[\s\S]*More phones[\s\S]*Kitchen/);
});

const LEAVINGS = [
  ["unlinking", (phoneId: string) => [ApiPath.UnlinkPhone, { phoneId }]],
  ["removing", (phoneId: string, agentId: string) => [ApiPath.RemoveAgentPhone, { agentId, phoneId }]],
] as const;

for (const [name, build] of LEAVINGS) {
  test(name + " the last phone ends both tokens at once, even while they are being renewed", async () => {
    const { get, stores, send, exchange, tokens, env, state } = await signedIn(1, 10);
    state.offline.add(ids[0]);
    const [agentId] = stores.keys();
    const group = env.AGENT_SET.get(env.AGENT_SET.idFromName(agentId));
    const pending = checkoutPhone(group, OWNER, ids[0]);
    assert.equal(pending.kind, "refresh");
    assert.equal((await send("ping")).status, 200);
    const [path, body] = build(ids[0], agentId);
    assert.equal((await get(path, JSON.stringify(body))).status, 200);
    state.offline.clear();
    assert.equal(await group.finishRefresh(ids[0], pending.lock, { seals: {}, expiresAtMs: Date.now() + 60000 }), "replaced");
    assert.equal(checkoutPhone(group, OWNER, ids[0]).kind, "signed_out");
    assert.equal((await send("ping")).status, 401);
    const refresh = await exchange("", { grant_type: "refresh_token", refresh_token: tokens.refresh_token });
    assert.equal(refresh.status, 400);
  });

  test(name + " a phone ends the connection on that phone only", async () => {
    const { get, endings, stores, exec } = await signedIn();
    const [agentId] = stores.keys();
    const [path, body] = build(ids[0], agentId);
    assert.equal((await get(path, JSON.stringify(body))).status, 200);
    assert.deepEqual(endings, [{ id: ids[0], ref: "agent" + ids[0], kind: NarrowKind.Revoke }]);
    assert.equal((await (await exec("work-phone")).json()).result.isError, true);
    assert.equal(await (await exec("tablet")).text(), "phone response");
  });
}

test("unlinking sends a signed revoke, retries it on the same phone socket and stops on confirmation", async t => {
  const { fixture, PhoneDO } = await import("../support/durable-objects.ts");
  const { FakeClock } = await import("../support/wake-world.ts");
  const { env, get } = await signedIn(1);
  const keys = await makeNarrowTestKeys();
  env.RELAY_NARROW_KEY = keys.privateKeyText;
  const id = ids[0];
  const sent: { path: string; id: string; body: string }[] = [];
  const isSent = [1, 2].map(() => Promise.withResolvers<void>());
  const socket = { send(text: string) {
    const frame = JSON.parse(text);
    if (frame.path === "/narrow") isSent[sent.push(frame) - 1].resolve();
  } };
  const db = fixture({ id, owner: "user_owner1" }, [socket]);
  const phone = new PhoneDO(db.ctx, env);
  Object.assign(env.PHONE.get(id), { queueEnding: phone.queueEnding.bind(phone), releaseOwner: phone.releaseOwner.bind(phone) });
  const clock = new FakeClock();
  t.mock.method(globalThis, "setTimeout", clock.setTimeout);
  t.mock.method(globalThis, "clearTimeout", clock.clearTimeout);
  assert.equal((await get(ApiPath.UnlinkPhone, JSON.stringify({ phoneId: id }))).status, 200);
  assert.equal(db.rows.has("owner"), false);
  assert.deepEqual(db.rows.get("pending_revocations"), ["agent" + id]);
  await isSent[0].promise;
  const [first] = sent;
  const body = JSON.parse(first.body);
  const command = { kind: NarrowKind.Revoke, ref: "agent" + id } as const;
  assert.ok(await isSignedBy(keys.publicKey, body.signature, buildNarrowStatement(id, body.seq, command)));
  await phone.webSocketMessage(socket as never, JSON.stringify({ id: first.id, t: "head", status: 503, headers: {} }));
  await clock.advanceBy(5000);
  await isSent[1].promise;
  const second = sent[1];
  assert.notEqual(second.id, first.id);
  assert.ok(JSON.parse(second.body).seq > body.seq);
  for (const part of [{ t: "head", status: 200, headers: {} }, { t: "chunk", data: '{"result":"applied"}' }, { t: "end" }]) {
    await phone.webSocketMessage(socket as never, JSON.stringify({ ...part, id: second.id }));
  }
  assert.equal(db.rows.has("pending_revocations"), false);
  await clock.advanceBy(60000);
  assert.equal(sent.length, 2);
});
