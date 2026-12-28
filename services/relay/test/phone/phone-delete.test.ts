import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture, PhoneDO } from "../support/durable-objects.ts";
import { sha256Hex } from "../../src/shared/logic.ts";

const secret = "a".repeat(64);

function socket() {
  const closed: unknown[] = [];
  return { closed, send: () => {}, close: (code: number, reason: string) => { closed.push([code, reason]); } };
}

async function phoneWith(rows: Record<string, unknown>) {
  const ws = socket();
  const f = fixture({ id: "0123456789ab", auth: { secretHash: await sha256Hex(secret), created: 1 }, ...rows }, [ws]);
  const phone = new PhoneDO(f.ctx, {});
  return { f, ws, phone };
}

test("delete with a wrong secret changes nothing", async () => {
  const { f, ws, phone } = await phoneWith({});
  const before = structuredClone(Object.fromEntries(f.rows));
  assert.equal(await phone.deletePhone("b".repeat(64)), false);
  assert.deepEqual(Object.fromEntries(f.rows), before);
  assert.deepEqual(ws.closed, []);
});

test("delete closes the phone's socket with 4002, clears storage and keeps the id retired", async () => {
  const { f, ws, phone } = await phoneWith({});
  assert.equal(await phone.deletePhone(secret), true);
  assert.deepEqual(ws.closed, [[4002, "deleted"]]);
  assert.deepEqual(Object.fromEntries(f.rows), { retired: true });
  assert.equal(await phone.init("0123456789ab", "hash"), false);
  assert.deepEqual(Object.fromEntries(f.rows), { retired: true });
});

test("retire clears a record nobody holds the secret for and keeps the id retired", async () => {
  const { f, phone } = await phoneWith({});
  await phone.retire();
  assert.deepEqual(Object.fromEntries(f.rows), { retired: true });
});

test("init refuses an id that is already enrolled", async () => {
  const { f, phone } = await phoneWith({});
  const auth = f.rows.get("auth");
  assert.equal(await phone.init("0123456789ab", "other"), false);
  assert.deepEqual(f.rows.get("auth"), auth);
  const empty = fixture({});
  assert.equal(await new PhoneDO(empty.ctx, {}).init("0123456789ab", "hash"), true);
  assert.equal(empty.rows.get("id"), "0123456789ab");
});

test("init stores the secret's hash and when the phone was enrolled, and nothing else", async () => {
  const empty = fixture({});
  await new PhoneDO(empty.ctx, {}).init("0123456789ab", "hash");
  assert.deepEqual(Object.keys(empty.rows.get("auth")).sort(), ["created", "secretHash"]);
  assert.equal(empty.rows.get("auth").secretHash, "hash");
});

test("giving up an address unlinks it from its owner's account", async () => {
  const unlinked: unknown[] = [];
  const ws = socket();
  const f = fixture({ id: "0123456789ab", owner: "user_owner1", auth: { secretHash: await sha256Hex(secret), created: 1 } }, [ws]);
  const owner = { removePhone: async (id: string) => { unlinked.push(id); } };
  const owners: string[] = [];
  const phone = new PhoneDO(f.ctx, { OWNER: { idFromName: (n: string) => { owners.push(n); return n; }, get: () => owner } });
  assert.equal(await phone.deletePhone(secret), true);
  assert.deepEqual(owners, ["user_owner1"]);
  assert.deepEqual(unlinked, ["0123456789ab"]);
});
