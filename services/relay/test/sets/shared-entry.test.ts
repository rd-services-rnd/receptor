import { test } from "node:test";
import assert from "node:assert/strict";
import { createApprovalKeys, openAddition } from "../../src/sets/set-addition.ts";
import { type Member, TokensEnd } from "../../src/sets/set-members.ts";
import { sealForSignIns } from "../../src/sets/set-phone.ts";
import { createSetKey, openPhone } from "../../src/sets/set-seal.ts";
import { isMember } from "../../src/sets/stored-members.ts";
import { env, buildIssue, buildProfile } from "../support/agent-sign-in.ts";
import { AgentSetDO, fixture } from "../support/durable-objects.ts";

const PIXEL = "000000000001";
const TABLET = "000000000002";
const ACCOUNT = "owner";
const LATER_MS = 900_000;
const [FIRST, SECOND, THIRD] = ["A", "B", "C"].map(buildProfile);

async function openSharedEntry() {
  const db = fixture({});
  const set = new AgentSetDO(db.ctx, env);
  const expiresAtMs = Date.now() + LATER_MS;
  await set.create(ACCOUNT, "client");
  set.add(ACCOUNT, { phoneId: PIXEL, name: "Pixel" }, buildIssue("pixel", expiresAtMs, [""]));
  set.advance(ACCOUNT, null, "flow");
  await set.finish(ACCOUNT, "flow", "code", FIRST);
  await set.rotate("code", "grant-A", null, FIRST.generation);
  await set.startJoin(ACCOUNT, "join", SECOND);
  assert.ok(await set.land(ACCOUNT, SECOND.publicKey, "nonce", { phoneId: TABLET, name: "Tablet" }, buildIssue("tablet", expiresAtMs, [SECOND.publicKey])));
  assert.ok(await set.finishJoin(ACCOUNT, "join", SECOND.publicKey, "code-B"));
  assert.ok(await set.rotate("code-B", "grant-B", null, SECOND.generation));
  return { db, set };
}

const listPhoneIds = (roster: { members: { phoneId: string }[] } | null) => roster?.members.map(({ phoneId }) => phoneId);

test("a sign-in is refused a phone approved only for another, at every door that leads to it", async () => {
  const { set } = await openSharedEntry();
  const [pixel, tablet] = set.roster()!.members;
  for (const [{ generation }, own, other] of [[FIRST, pixel, tablet], [SECOND, tablet, pixel]] as const) {
    assert.deepEqual(listPhoneIds(set.findRosterForSignIn(generation)), [own.phoneId]);
    assert.deepEqual(listPhoneIds(set.authoriseRosterAndRetireRetry(generation, "access")), [own.phoneId]);
    assert.deepEqual(listPhoneIds(set.transferMembers(generation)), [own.phoneId]);
    assert.deepEqual(set.checkoutForGrant(other.phoneId, ACCOUNT, generation), { kind: "signed_out" });
    const { tokenRef } = set.checkoutForGrant(own.phoneId, ACCOUNT, generation) as { tokenRef: string };
    assert.notEqual(set.begin(generation, own, tokenRef), null);
    assert.equal(set.begin(generation, other, "tabletB"), null);
    assert.equal(set.begin(generation, other, "pixel"), null);
  }
  assert.equal(set.findRosterForSignIn(THIRD.generation), null);
  assert.equal(set.checkoutForGrant(PIXEL, ACCOUNT, THIRD.generation), null);
});

test("tokens sealed for one sign-in don't open with another's key", async () => {
  const [mine, theirs] = [createSetKey(), createSetKey()];
  const id = "a".repeat(32);
  const [myKeys, theirKeys] = [await createApprovalKeys(mine, id), await createApprovalKeys(theirs, id)];
  const issued = { expiresAtMs: 1, tokens: { access: "access", refresh: "refresh", clientId: "client" } };
  const { seals } = await sealForSignIns({ id, account: ACCOUNT, phoneId: PIXEL, origin: "https://relay.test" }, issued, [{ id: "mine", publicKey: myKeys.publicKey }], null);
  const { sealed, sender } = seals.mine;
  const open = async (key: string, locked: string) => {
    const opening = await openAddition(key, id, locked, sender!);
    return opening === null ? null : openPhone(opening, id, PIXEL, sealed);
  };
  assert.deepEqual(await open(mine, myKeys.locked), issued.tokens);
  assert.equal(await open(theirs, theirKeys.locked), null);
  assert.equal(await open(theirs, myKeys.locked), null);
  assert.equal(await openPhone(theirs, id, PIXEL, sealed), null);
});

test("a phone being asked for approval isn't signed out when its earlier tokens stop working", async () => {
  const { set } = await openSharedEntry();
  const { tokenRef } = set.checkoutForGrant(PIXEL, ACCOUNT, FIRST.generation) as { tokenRef: string };
  await set.saveQuestion({ nonce: "asked", phoneId: PIXEL, endsAtMs: Date.now() + LATER_MS, sealed: null });
  assert.equal(await set.signOut(PIXEL, tokenRef), TokensEnd.Awaiting);
  assert.equal(await set.dropMemberEndedOnPhone(ACCOUNT, PIXEL, "ref"), false);
  set.dropQuestion("asked");
  assert.equal(await set.signOut(PIXEL, tokenRef), TokensEnd.Ended);
  assert.equal(set.authoriseRosterAndRetireRetry(FIRST.generation, "access"), null);
  assert.deepEqual(listPhoneIds(set.authoriseRosterAndRetireRetry(SECOND.generation, "access")), [TABLET]);
});

test("a phone approved again is told about the agent's latest read, even one made on that phone", async () => {
  const { set } = await openSharedEntry();
  const [pixel] = set.roster()!.members;
  const begin = (member: typeof pixel) => {
    const { tokenRef } = set.checkoutForGrant(PIXEL, ACCOUNT, FIRST.generation) as { tokenRef: string };
    return set.begin(FIRST.generation, member, tokenRef) as { id: string; source: string | null };
  };
  const reading = begin(pixel);
  assert.equal(reading.source, null);
  set.end(reading.id, true);
  assert.equal(begin(pixel).source, null);
  await set.startJoin(ACCOUNT, "join-again", THIRD);
  const issue = buildIssue("pixel-again", Date.now() + LATER_MS, [FIRST.publicKey, THIRD.publicKey]);
  assert.ok(await set.land(ACCOUNT, THIRD.publicKey, "nonce", { phoneId: PIXEL, name: "Pixel" }, issue));
  assert.equal(begin(pixel).source, pixel.device);
});

test("a phone removed and added again is told about a read made on it before", async () => {
  const { set } = await openSharedEntry();
  const { tokenRef } = set.checkoutForGrant(TABLET, ACCOUNT, SECOND.generation) as { tokenRef: string };
  const tablet = set.roster()!.members[1];
  const reading = set.begin(SECOND.generation, tablet, tokenRef) as { id: string };
  set.end(reading.id, true);
  assert.ok(await set.removePhone(ACCOUNT, TABLET));
  set.add(ACCOUNT, { phoneId: TABLET, name: "Tablet" }, buildIssue("tablet-again", Date.now() + LATER_MS, [FIRST.publicKey]));
  const again = set.roster()!.members.find(({ phoneId }) => phoneId === TABLET)!;
  const { tokenRef: newRef } = set.checkoutForGrant(TABLET, ACCOUNT, FIRST.generation) as { tokenRef: string };
  assert.equal((set.begin(FIRST.generation, again, newRef) as { source: string | null }).source, again.device);
});

test("one answer is redeemed once, and can be tried again when it wasn't sent", async () => {
  const { set } = await openSharedEntry();
  await set.saveQuestion({ nonce: "asked", phoneId: PIXEL, endsAtMs: Date.now() + LATER_MS, sealed: "sealed" });
  assert.deepEqual([set.claimAnswer("asked"), set.claimAnswer("asked")], [true, false]);
  set.releaseAnswer("asked");
  assert.equal(set.claimAnswer("asked"), true);
  assert.equal(set.claimAnswer("unknown"), false);
});

const [A, B] = [FIRST.publicKey, SECOND.publicKey];
const PHONE = { phoneId: PIXEL, name: "Pixel", device: "pixel", membership: "m", joinedAtMs: 1 };
const ACTIVE = { kind: "active", tokenRef: "a", expiresAtMs: 9 } as const;

for (const [name, member] of Object.entries<Member>({
  "a phone only the first sign-in has": { ...PHONE, access: ACTIVE, seals: { [A]: { sealed: "a" } } },
  "a phone two sign-ins share": { ...PHONE, access: ACTIVE, seals: { [A]: { sealed: "a" }, [B]: { sealed: "b", sender: B } } },
  "a shared phone being renewed": { ...PHONE, access: { ...ACTIVE, kind: "refreshing", lock: "l", deadlineMs: 5 }, seals: { [A]: { sealed: "a" }, [B]: { sealed: "b" } } },
  "a phone only a later sign-in has": { ...PHONE, access: { ...ACTIVE, tokenRef: "b" }, seals: { [B]: { sealed: "b" } } },
  "a shared phone the first sign-in holds no tokens for": { ...PHONE, access: { ...ACTIVE, tokenRef: "b" }, seals: { [A]: null, [B]: { sealed: "b" } } },
  "a shared phone that signed out": { ...PHONE, access: { kind: "signed_out" }, seals: { [A]: null, [B]: null } },
})) test(`${name} reads back as it was saved`, () => {
  const stored = JSON.parse(JSON.stringify(member));
  assert.ok(isMember(stored));
  assert.deepEqual(stored, member);
});
