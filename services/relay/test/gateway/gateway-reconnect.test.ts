import { test } from "node:test";
import assert from "node:assert/strict";
import { linkAccountPhone } from "../../src/owner/owner-phone.ts";
import { buildEnrolWorld, enrolPhone, OWNER_EMAIL } from "../support/enrol-world.ts";

const ACCOUNT = "user_owner1";
const GONE_PHONE = "fedcba987654";

type World = ReturnType<typeof buildEnrolWorld>;

function listOwnedPhonesOffTheList({ owners, phones }: World): string[] {
  const listed = (owners.get(ACCOUNT)?.rows.get("phones") ?? []) as string[];
  return [...phones].filter(([id, f]) => f.rows.get("owner") === ACCOUNT && !listed.includes(id)).map(([id]) => id);
}

function failPhoneCall(env: Record<string, unknown>, phone: string, method: string): () => void {
  const stub = (env.PHONE as { get: (name: string) => Record<string, unknown> }).get(phone);
  stub[method] = () => Promise.reject(new Error("Durable Object call failed"));
  return () => { delete stub[method]; };
}

function openPhoneSocket({ phones }: World, id: string): unknown[] {
  const sent: unknown[] = [];
  phones.get(id)!.ctx.acceptWebSocket({ send: (text: string) => { sent.push(JSON.parse(text)); } } as never, ["phone"]);
  return sent;
}

test("a replacement whose release of the old phone fails keeps the old phone on the account, and a retry releases it", async () => {
  const world = buildEnrolWorld();
  const { env, owners, phones } = world;
  const first = await enrolPhone(env);
  const restoreRelease = failPhoneCall(env, first, "releaseOwnerToReplacement");
  await assert.rejects(enrolPhone(env, first));
  assert.deepEqual(listOwnedPhonesOffTheList(world), []);
  assert.deepEqual(owners.get(ACCOUNT)!.rows.get("phones"), [first]);
  restoreRelease();
  const second = await enrolPhone(env, first);
  assert.deepEqual(owners.get(ACCOUNT)!.rows.get("phones"), [second]);
  assert.equal(phones.get(first)!.rows.has("owner"), false);
  assert.equal(phones.get(first)!.rows.get("replacedBy"), second);
  assert.deepEqual(listOwnedPhonesOffTheList(world), []);
});

test("a replacement whose link of the new phone fails leaves no phone the account owns off its list", async () => {
  const world = buildEnrolWorld();
  const { env, owners } = world;
  const first = await enrolPhone(env);
  failPhoneCall(env, GONE_PHONE, "linkOwner");
  await assert.rejects(linkAccountPhone(env as never, ACCOUNT, GONE_PHONE, { kind: "replace", phoneId: first }));
  assert.deepEqual(listOwnedPhonesOffTheList(world), []);
  assert.deepEqual(owners.get(ACCOUNT)!.rows.get("phones"), [GONE_PHONE]);
});

test("a replacement by a phone with no Receptor address keeps the old phone linked to the account", async () => {
  const { env, owners, phones } = buildEnrolWorld();
  const first = await enrolPhone(env);
  const kept = await enrolPhone(env, "new");
  assert.deepEqual(await linkAccountPhone(env as never, ACCOUNT, GONE_PHONE, { kind: "replace", phoneId: first }), { kind: "unknown" });
  assert.deepEqual(owners.get(ACCOUNT)!.rows.get("phones"), [kept, first]);
  assert.equal(phones.get(first)!.rows.get("owner"), ACCOUNT);
  assert.equal(phones.get(first)!.rows.has("replacedBy"), false);
  assert.equal(phones.get(GONE_PHONE)!.rows.has("owner"), false);
});

test("a failed replacement never links a phone the account didn't release", async () => {
  const { env, phones } = buildEnrolWorld();
  const first = await enrolPhone(env);
  phones.get(first)!.rows.delete("owner");
  phones.get(first)!.rows.set("replacedBy", GONE_PHONE);
  assert.deepEqual(await linkAccountPhone(env as never, ACCOUNT, GONE_PHONE, { kind: "replace", phoneId: first }), { kind: "unknown" });
  assert.equal(phones.get(first)!.rows.has("owner"), false);
});

test("a phone the account takes back from its replacement is told an account owns it, and the replacement is told none does", async () => {
  const world = buildEnrolWorld();
  const first = await enrolPhone(world.env);
  const second = await enrolPhone(world.env, first);
  const sentToFirst = openPhoneSocket(world, first);
  const sentToSecond = openPhoneSocket(world, second);
  assert.deepEqual(await linkAccountPhone(world.env as never, ACCOUNT, first, { kind: "replace", phoneId: second }), { kind: "linked" });
  assert.deepEqual(sentToFirst, [{ t: "owner", linked: true, account: OWNER_EMAIL }]);
  assert.deepEqual(sentToSecond, [{ t: "owner", linked: false }]);
});

test("a phone whose replacement fails is told an account owns it again", async () => {
  const world = buildEnrolWorld();
  const first = await enrolPhone(world.env);
  const sent = openPhoneSocket(world, first);
  assert.deepEqual(await linkAccountPhone(world.env as never, ACCOUNT, GONE_PHONE, { kind: "replace", phoneId: first }), { kind: "unknown" });
  assert.deepEqual(sent, [{ t: "owner", linked: false }, { t: "owner", linked: true, account: OWNER_EMAIL }]);
});
