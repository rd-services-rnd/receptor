import { test } from "node:test";
import assert from "node:assert/strict";
import { AgentSetDO, fixture } from "../support/durable-objects.ts";
import { env, buildIssue, buildProfile, checkoutPhone } from "../support/agent-sign-in.ts";
import { createSetKey, findSetSecret, openPhone, sealPhone } from "../../src/sets/set-seal.ts";

const a = "000000000001";
const b = "000000000002";
const account = "owner";
const client = "https://client.example/client.json";
const profile = buildProfile("A");
const { generation, publicKey } = profile;
const expired = buildIssue("expired", 0, [""]);
const fresh = buildIssue("fresh", Date.now() + 900_000, ["", publicKey]);
const EXPIRED_REF = "expired";
const FRESH_REF = "freshA";

async function setup() {
  const db = fixture({});
  const set = new AgentSetDO(db.ctx, env);
  assert.ok(await set.create(account, client));
  assert.equal(set.add(account, { phoneId: a, name: "Work phone" }, expired), "work-phone");
  assert.equal(set.add(account, { phoneId: b, name: "Work phone" }, expired), "work-phone-2");
  await signIn(set);
  return { set, db };
}

async function signIn(set: InstanceType<typeof AgentSetDO>) {
  assert.ok(set.advance(account, null, "flow"));
  assert.ok(await set.finish(account, "flow", "code", profile));
  assert.ok(await set.rotate("code", "refresh", null, generation));
}

test("the alarm follows the earliest sign-in expiry or pending phone retry", async (t) => {
  const start = Date.now();
  let now = start;
  t.mock.method(Date, "now", () => now);
  const db = fixture({});
  const set = new AgentSetDO(db.ctx, env);
  await set.create(account, client);
  set.add(account, { phoneId: a, name: "Work" }, fresh);
  set.add(account, { phoneId: b, name: "Home" }, { ...fresh, connectionRef: "b".repeat(32) });
  await signIn(set);
  const firstExpiry = start + 30 * 86_400_000;
  assert.equal(db.alarms.at(-1), firstExpiry);

  now += 60_000;
  const second = buildProfile("B");
  assert.ok(await set.startJoin(account, "join", second));
  assert.equal(db.alarms.at(-1), now + 15 * 60_000);
  assert.ok(await set.land(account, second.publicKey, "nonce", { phoneId: a, name: "Work" }, buildIssue("work", now + 900_000, [publicKey, second.publicKey])));
  assert.ok(await set.finishJoin(account, "join", second.publicKey, "second-code"));
  assert.equal(db.alarms.at(-1), now + 2 * 60_000);
  assert.ok(await set.rotate("second-code", "second-refresh", null, second.generation));
  assert.equal(db.alarms.at(-1), firstExpiry);

  assert.ok(await set.startJoin(account, "next", buildProfile("C")));
  assert.ok(await set.removePhone(account, b));
  assert.equal(db.alarms.at(-1), now + 30_000);

  now += 1_000;
  assert.ok(await set.disconnect(account));
  assert.equal(db.alarms.at(-1), now + 30_000);
});

const checkout = (set: InstanceType<typeof AgentSetDO>, phoneId: string) => checkoutPhone(set, account, phoneId) as { kind: string; lock: string; sealed: string; tokenRef: string; deadlineMs: number };

test("every relay needs a set binding and a separate valid key", () => {
  const env = { DEVICE_SET_KEY: createSetKey(), AGENT_SET: {} };
  assert.equal(findSetSecret(env), env.DEVICE_SET_KEY);
  assert.equal(findSetSecret({ ...env, AGENT_SET: undefined }), null);
  assert.equal(findSetSecret({ ...env, DEVICE_SET_KEY: "short" }), null);
});

test("a storage copy cannot open a credential or move it to another phone or set", async () => {
  const key = createSetKey();
  const tokens = { access: "access-value", refresh: "refresh-value", clientId: "client-value" };
  const sealed = await sealPhone(key, "set", a, tokens);
  const db = fixture({});
  const set = new AgentSetDO(db.ctx, env);
  await set.create(account, client);
  assert.equal(set.add(account, { phoneId: a, name: "All" }, { ...fresh, seals: { "": { sealed } } }), "all-2");
  const stored = JSON.stringify([...db.rows]);
  for (const secret of [...Object.values(tokens), key]) assert.ok(!stored.includes(secret));
  assert.deepEqual(await openPhone(key, "set", a, sealed), tokens);
  assert.equal(await openPhone(createSetKey(), "set", a, sealed), null);
  assert.equal(await openPhone(key, "set", b, sealed), null);
  assert.equal(await openPhone(key, "other", a, sealed), null);
  assert.equal(await openPhone(key, "set", a, "AA" + sealed), null);
});

test("a refresh lock survives eviction and leaves other phones independent", async () => {
  const { set, db } = await setup();
  const first = checkout(set, a);
  assert.equal(first.kind, "refresh");
  const next = new AgentSetDO(db.ctx, env);
  assert.deepEqual(checkout(next, a), { kind: "busy" });
  assert.equal(checkout(next, b).kind, "refresh");
  assert.equal(await next.finishRefresh(a, "wrong", fresh), "replaced");
  assert.equal(await next.finishRefresh(a, first.lock, fresh), "saved");
  assert.equal(await next.finishRefresh(a, first.lock, "signed_out"), "replaced");
  assert.equal(await next.signOut(a, EXPIRED_REF), "replaced");
  assert.deepEqual(checkout(next, a), { kind: "access", sealed: FRESH_REF, tokenRef: FRESH_REF, locked: profile.locked });
});

test("an unanswered refresh releases the lock with the original tokens", async () => {
  const { set } = await setup();
  const first = checkout(set, a);
  assert.equal(await set.finishRefresh(a, first.lock, "not_sent"), "saved");
  const second = checkout(set, a);
  assert.notEqual(second.lock, first.lock);
  assert.equal(await set.finishRefresh(a, second.lock, "signed_out"), "ended");
  assert.equal(checkout(set, a).kind, "signed_out");
  assert.equal(checkout(set, b).kind, "refresh");
});

test("removal defeats a late refresh and deletion destroys the remaining ciphertext", async () => {
  const { set, db } = await setup();
  assert.equal(set.add("other", { phoneId: a, name: "A" }, fresh), null);
  assert.equal(set.add(account, { phoneId: a, name: "A" }, fresh), null);
  assert.equal(await set.removePhone("other", a), null);
  const first = checkout(set, a);
  assert.ok(await set.removePhone(account, a));
  assert.equal(await set.finishRefresh(a, first.lock, fresh), "replaced");
  assert.deepEqual(set.roster()?.members.map(m => m.phoneId), [b]);
  assert.equal(await set.disconnect("other"), null);
  assert.ok(await set.disconnect(account));
  assert.equal(db.rows.size, 0);
  assert.equal(set.roster(), null);
});

test("a cut, missing or concurrent read survives until the destination confirms delivery", async () => {
  const { set, db } = await setup();
  for (const id of [a, b]) await set.finishRefresh(id, checkout(set, id).lock, fresh);
  const [source, destination] = set.roster()!.members;
  const first = set.begin(generation, source, FRESH_REF) as { id: string; source: string | null };
  assert.equal(first.source, null);
  const next = new AgentSetDO(db.ctx, env);
  const concurrent = next.begin(generation, destination, FRESH_REF) as { id: string; source: string | null };
  assert.equal(concurrent.source, "work-phone");
  next.end(first.id, null);
  next.end(concurrent.id, null);
  const afterCut = next.begin(generation, destination, FRESH_REF) as { id: string; source: string | null };
  assert.equal(afterCut.source, "work-phone");
  const later = next.begin(generation, source, FRESH_REF) as { id: string; source: string | null };
  next.end(later.id, true);
  next.end(afterCut.id, false);
  const afterRace = next.begin(generation, destination, FRESH_REF) as { id: string; source: string | null };
  assert.equal(afterRace.source, "work-phone");
  next.end(afterRace.id, false);
  assert.equal((next.begin(generation, destination, FRESH_REF) as { source: null }).source, null);
});

test("a renamed or replaced member cannot receive a call selected before checkout", async () => {
  const set = new AgentSetDO(fixture({}).ctx, env);
  await set.create(account, client);
  set.add(account, { phoneId: b, name: "Hall" }, fresh);
  set.add(account, { phoneId: a, name: "Kitchen" }, fresh);
  await signIn(set);
  const findKitchen = () => set.roster()!.members.find(({ phoneId }) => phoneId === a)!;
  const selected = findKitchen();
  assert.equal(set.rename(account, a, "office"), "renamed");
  assert.equal(set.begin(generation, selected, FRESH_REF), null);
  assert.ok(await set.removePhone(account, a));
  assert.equal(set.add(account, { phoneId: a, name: "Kitchen" }, fresh), "kitchen");
  assert.equal(set.begin(generation, selected, FRESH_REF), null);
  assert.ok(set.begin(generation, findKitchen(), FRESH_REF));
});

test("a call is counted for its agent by the day, and a call that arrives after the agent has gone leaves no record", async () => {
  const { set, db } = await setup();
  const day = Date.UTC(2026, 11, 22, 23, 59);
  const readRecord = () => db.rows.get("record") as { dayCalls: unknown; lastUsedAtMs: number };
  set.recordCall(day, generation);
  set.recordCall(day, generation);
  assert.deepEqual(readRecord().dayCalls, { date: "2026-12-22", count: 2 });
  set.recordCall(day + 120_000, generation);
  assert.deepEqual(readRecord().dayCalls, { date: "2026-12-23", count: 1 });
  assert.equal(readRecord().lastUsedAtMs, day + 120_000);
  const gone = fixture({});
  new AgentSetDO(gone.ctx, env).recordCall(day, generation);
  assert.equal(gone.rows.size, 0);
});

test("after restart an expired lock can be replaced but revocation beats both completions", async t => {
  const { set, db } = await setup();
  const first = checkout(set, a);
  t.mock.method(Date, "now", () => first.deadlineMs);
  const restarted = new AgentSetDO(db.ctx, env);
  const second = checkout(restarted, a);
  assert.equal(second.kind, "refresh");
  assert.notEqual(first.lock, second.lock);
  assert.equal(first.sealed, second.sealed);
  assert.equal(await restarted.finishRefresh(a, first.lock, fresh), "replaced");
  assert.ok(await restarted.removePhone(account, a));
  assert.equal(await restarted.finishRefresh(a, second.lock, fresh), "replaced");
  assert.equal(checkout(restarted, a).kind, "signed_out");
});

test("account revocation invalidates pending refreshes before offline delivery and deletion", async () => {
  const { set } = await setup();
  const pending = checkout(set, a);
  await set.disconnect(account);
  assert.equal(await set.finishRefresh(a, pending.lock, fresh), "replaced");
  assert.equal(checkout(set, a).kind, "signed_out");
  assert.equal(checkout(set, b).kind, "signed_out");
});
