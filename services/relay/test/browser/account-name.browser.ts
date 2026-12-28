import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { CONTROL } from "./support/hosts.ts";
import { RelayWorld, TestOwner } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";
import { signClerkToken } from "./support/sign-in-issuer.ts";
import { waitFor } from "./support/wait-for.ts";

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const lastFrame = (phone: ScriptedPhone) => phone.ownerFrames.at(-1);

function hears(phone: ScriptedPhone, account: string | null): Promise<void> {
  const expected = JSON.stringify(account === null ? { t: "owner", linked: false } : { t: "owner", linked: true, account });
  return waitFor(() => JSON.stringify(lastFrame(phone)) === expected, `${phone.name} hears ${expected}, not ${JSON.stringify(lastFrame(phone))}`);
}

async function signIn({ identity: { subject, email } }: TestOwner): Promise<void> {
  const res = await new TestOwner(world, { subject, email }).post("/signin?next=%2F", new URLSearchParams({ token: signClerkToken(subject, email) }));
  assert.equal(res.status, 303);
}

async function link(owner: TestOwner, phone: ScriptedPhone, replacedPhoneId: string | null = null): Promise<void> {
  const res = await world.fetch(`${CONTROL}/v1/phone/link-code`, { method: "POST", headers: { Authorization: phone.authorization } });
  const { code } = await res.json() as { code: string };
  assert.deepEqual(await (await owner.post("/api/phone/link", { code, replacedPhoneId })).json(), { kind: "linked", phoneId: phone.id });
}

test("a phone hears its account's email when it is linked and each time it connects", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  await hears(phone, owner.identity.email);
  phone.ownerFrames = [];
  await phone.goOffline();
  await phone.goOnline();
  await hears(phone, owner.identity.email);
  assert.equal(phone.ownerFrames.length, 1);
});

test("an online phone hears a changed email at the next sign-in, and nothing when it is the same", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  await hears(phone, owner.identity.email);
  const heard = phone.ownerFrames.length;
  await signIn(owner);
  assert.equal(phone.ownerFrames.length, heard);
  const renamed = new TestOwner(world, { ...owner.identity, email: "renamed@example.com" });
  await signIn(renamed);
  await hears(phone, "renamed@example.com");
});

test("an unlinked phone hears only that no account owns it", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  await owner.post("/api/phone/unlink", { phoneId: phone.id });
  await hears(phone, null);
});

test("a phone moved to another account hears the new email, online or when it comes back", async () => {
  const [first, second] = [world.createOwner(), world.createOwner()];
  const phone = await first.addPhone("Pixel");
  await link(second, phone);
  await hears(phone, second.identity.email);
  await phone.goOffline();
  await link(first, phone);
  phone.ownerFrames = [];
  await phone.goOnline();
  await hears(phone, first.identity.email);
});

test("a replaced phone hears it has no account and the new one hears whose it is", async () => {
  const [owner, other] = [world.createOwner(), world.createOwner()];
  const [old, next] = [await owner.addPhone("Old"), await other.addPhone("New")];
  await link(owner, next, old.id);
  await hears(old, null);
  await hears(next, owner.identity.email);
});

test("a deleted account keeps no email", async () => {
  const owner = world.createOwner();
  const { subject } = owner.identity;
  await owner.addPhone("Pixel");
  await world.callObject("OWNER", subject, "applyClerkChange", subject, "deleted", 1);
  assert.equal(await world.callObject("OWNER", subject, "findAccountEmail"), null);
  await world.callObject("OWNER", subject, "saveAccountEmail", owner.identity.email);
  assert.equal(await world.callObject("OWNER", subject, "findAccountEmail"), null);
});
