import { UsageKey } from "../../src/usage/meter.ts";
import { readProtocolRelay } from "../support/protocol-relay-file.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { createHmac, randomBytes } from "node:crypto";
import { worker, namespace, buildWorld, linkOwnerPhone, ownerCookie } from "../support/gateway-world.ts";
import { fixture, OwnerDO, PhoneDO } from "../support/durable-objects.ts";
import { ApiPath } from "../../src/api/owner-api.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { checkoutPhone } from "../support/agent-sign-in.ts";
import { ids, OWNER, signedIn } from "../support/set-world.ts";
import { makeNarrowTestKeys } from "../support/narrow-keys.ts";

const secret = randomBytes(32);
const signing = { CLERK_WEBHOOK_SIGNING_SECRET: "whsec_" + secret.toString("base64") };
const route = readProtocolRelay().control.clerkWebhook;
const url = "https://api.example.test" + route.path;
const account = "user_owner1";
const now = Date.now();

function post(env: Record<string, unknown>, type: string, banned?: boolean, timestamp = now, age = 0, tamper = false) {
  const body = JSON.stringify({ type, timestamp, data: { id: account, banned } });
  const time = Math.floor(Date.now() / 1000) - age;
  const id = "msg_" + randomBytes(10).toString("hex");
  const signature = createHmac("sha256", secret).update([id, time, body].join(".")).digest("base64");
  return worker.fetch(new Request(url, { method: route.method, body: body + (tamper ? " " : ""), headers: {
    "svix-id": id, "svix-timestamp": String(time), "svix-signature": "v1,AAAA v1," + signature,
  } }), env as never);
}

for (const type of ["user.deleted", "user.updated"]) {
  test(type + " cuts off a live grant and owner session and removes linked phones", async () => {
    const { env, send, exchange, tokens, get, stores } = await signedIn(2, 10);
    const [id] = stores.keys();
    const group = env.AGENT_SET.get(env.AGENT_SET.idFromName(id));
    const pending = checkoutPhone(group, OWNER, ids[0]);
    assert.equal(pending.kind, "refresh");
    Object.assign(env, signing, { RELAY_NARROW_KEY: (await makeNarrowTestKeys()).privateKeyText });
    const owner = new OwnerDO(fixture({}, [], account).ctx, env as never);
    env.OWNER = namespace(() => owner);
    const phones = ids.slice(0, 2).map(id => fixture({ id, owner: account, auth: { secretHash: "a".repeat(64), created: 1 }, pushToken: {} }));
    env.PHONE = namespace(id => new PhoneDO(phones[ids.indexOf(id)].ctx, env as never));
    for (const id of ids.slice(0, 2)) owner.addPhoneInPlaceOf(id, null);
    for (const [i, id] of [...stores.keys()].entries()) await owner.saveAgentSet(id, now, `client${i}`);
    assert.equal((await send("ping")).status, 200);
    assert.equal((await get(ApiPath.Overview)).status, 200);
    assert.equal((await post(env, type, true)).status, 204);
    assert.equal(await group.finishRefresh(ids[0], pending.lock, { seals: {}, expiresAtMs: Date.now() + 60000 }), "replaced");
    assert.equal(checkoutPhone(group, OWNER, ids[0]).kind, "signed_out");
    assert.equal((await send("ping")).status, 401);
    assert.equal((await exchange("", { grant_type: "refresh_token", refresh_token: tokens.refresh_token })).status, 400);
    assert.equal((await get(ApiPath.Overview)).status, 401);
    assert.deepEqual(owner.listAgentSets(), []);
    assert.deepEqual(owner.listPhones(), []);
    for (const [i, phone] of phones.entries()) {
      assert.equal(phone.rows.has("owner"), false);
      assert.equal(phone.rows.has("auth"), type !== "user.deleted");
      assert.equal(phone.rows.has("pushToken"), type !== "user.deleted");
      assert.equal(phone.rows.has("retired_disconnect"), type === "user.deleted");
      assert.deepEqual(phone.rows.get("pending_revocations"), ["agent" + ids[i]]);
    }
    assert.equal((await post(env, type, true)).status, 204);
    assert.equal((await post(env, "user.updated", false, now - 1)).status, 204);
    assert.equal((await get(ApiPath.Overview)).status, 401);
    assert.equal((await post(env, "user.updated", false, now + 1)).status, 204);
    assert.equal((await get(ApiPath.Overview)).status, 401);
    assert.equal(owner.isBlocked(Date.now() + 1000), type === "user.deleted");
    assert.equal((await send("ping")).status, 401);
  });
}

test("only fresh signed changes can release the actual phone link", async () => {
  const { env, phoneRows } = await buildWorld();
  await linkOwnerPhone(env);
  assert.equal(phoneRows.rows.get("owner"), account);
  assert.equal((await post(env, "user.deleted")).status, 503);
  Object.assign(env, signing);
  assert.equal((await post(env, "user.deleted", undefined, now, 0, true)).status, 401);
  assert.equal((await post(env, "user.deleted", undefined, now, 600)).status, 401);
  assert.equal((await post(env, "user.updated")).status, 400);
  assert.equal(phoneRows.rows.get("owner"), account);
  assert.equal((await post(env, "user.deleted")).status, 204);
  assert.equal(phoneRows.rows.has("owner"), false);
});

test("a ban that arrives after its unban still ends earlier access once, and leaves the account active", async () => {
  const { env, phoneRows } = await buildWorld();
  Object.assign(env, signing);
  await linkOwnerPhone(env);
  const cookie = await ownerCookie(account, { issuedAtMs: now - 5000 });
  const overview = () => worker.fetch(new Request(GATEWAY_ORIGIN + ApiPath.Overview, { headers: { Cookie: cookie } }), env as never);
  assert.equal((await overview()).status, 200);
  assert.equal((await post(env, "user.updated", false, now - 1000)).status, 204);
  assert.equal(phoneRows.rows.get("owner"), account);
  assert.equal((await post(env, "user.updated", true, now - 2000)).status, 204);
  assert.equal(phoneRows.rows.has("owner"), false);
  assert.equal((await overview()).status, 401);
  await linkOwnerPhone(env);
  assert.equal(phoneRows.rows.get("owner"), account);
  assert.equal((await post(env, "user.updated", true, now - 2000)).status, 204);
  assert.equal(phoneRows.rows.get("owner"), account);
});

test("a deletion counts even when a later change arrived first", async () => {
  const { env, phoneRows } = await buildWorld();
  Object.assign(env, signing);
  await linkOwnerPhone(env);
  assert.equal((await post(env, "user.updated", false, now)).status, 204);
  assert.equal((await post(env, "user.deleted", undefined, now - 1000)).status, 204);
  assert.equal(phoneRows.rows.has("owner"), false);
});

test("a retried ban completes interrupted clean-up without allowing requests in between", async () => {
  const { env, send, stores, tokens, exchange } = await signedIn();
  Object.assign(env, signing);
  const db = fixture({}, [], account);
  const owner = new OwnerDO(db.ctx, env as never);
  for (const [i, id] of [...stores.keys()].entries()) await owner.saveAgentSet(id, now, `client${i}`);
  for (const id of ids.slice(0, 2)) owner.addPhoneInPlaceOf(id, null);
  env.OWNER = namespace(() => owner);
  const sets = env.AGENT_SET;
  env.AGENT_SET = namespace(() => { throw new Error("Unavailable"); });
  assert.equal((await post(env, "user.updated", true)).status, 503);
  env.AGENT_SET = sets;
  assert.equal((await send("ping")).status, 401);
  assert.equal((await exchange("", { grant_type: "refresh_token", refresh_token: tokens.refresh_token })).status, 400);
  const resumed = new OwnerDO(db.ctx, env as never);
  env.OWNER = namespace(() => resumed);
  assert.equal((await post(env, "user.updated", true)).status, 204);
  assert.deepEqual(resumed.listAgentSets(), []);
  assert.deepEqual(resumed.listPhones(), []);
  assert.equal((await post(env, "user.updated", false, now + 1)).status, 204);
  assert.equal(await resumed.saveAgentSet("unused", now - 1, "client"), false);
  assert.equal((await send("ping")).status, 401);
});

test("deletion clears every usage period and blocks late writes while a ban preserves totals", async () => {
  const { env } = await buildWorld();
  Object.assign(env, signing);
  const db = fixture({});
  const owner = new OwnerDO(db.ctx, env as never);
  env.OWNER = namespace(() => owner);
  const usage = () => [...db.rows.keys()].filter(key => key.startsWith(UsageKey.Prefix));
  owner.admitToolCall(now);
  owner.recordFileLinkRequest(now);
  assert.equal(usage().length, 3);
  assert.equal((await post(env, "user.updated", true)).status, 204);
  assert.equal(usage().length, 3);
  assert.equal((await post(env, "user.deleted", undefined, now + 1)).status, 204);
  assert.deepEqual(usage(), []);
  owner.admitToolCall(now);
  owner.recordFileLinkRequest(now);
  assert.deepEqual(usage(), []);
});

test("a repeated deletion clears totals left by an earlier deployment", async () => {
  const { env } = await buildWorld();
  Object.assign(env, signing);
  const db = fixture({});
  env.OWNER = namespace(() => new OwnerDO(db.ctx, env as never));
  assert.equal((await post(env, "user.deleted")).status, 204);
  const key = UsageKey.Month + "2025-01";
  db.rows.set(key, { requests: 1, bytes: 10, durationMs: 1 });
  assert.equal((await post(env, "user.deleted")).status, 204);
  assert.equal(db.rows.has(key), false);
});
