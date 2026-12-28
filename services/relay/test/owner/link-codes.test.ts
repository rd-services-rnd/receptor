import { test } from "node:test";
import assert from "node:assert/strict";
import { fixture, LinkCodesDO, OwnerDO } from "../support/durable-objects.ts";
import { buildLinkCode, LINK_CODE_TTL_MS, LINK_TRIES_MAX, LINK_TRY_WINDOW_MS, parseLinkCode } from "../../src/owner/link-code.ts";

test("a link code is twelve characters from an alphabet with no look-alikes, shown in three groups", () => {
  const code = buildLinkCode(new Uint8Array([0, 1, 2, 3, 4, 5, 30, 31, 10, 11, 12, 13]));
  assert.equal(code, "0123-45YZ-ABCD");
  assert.match(buildLinkCode(crypto.getRandomValues(new Uint8Array(12))), /^[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/);
});

test("a typed link code is read the way people type it", () => {
  assert.equal(parseLinkCode("0123-45yz-abcd"), "012345YZABCD");
  assert.equal(parseLinkCode(" 0123 45yz abcd "), "012345YZABCD");
  assert.equal(parseLinkCode("OIL0-45YZ-ABCD"), "011045YZABCD");
  assert.equal(parseLinkCode("0123-45YZ-ABC"), null);
  assert.equal(parseLinkCode("0123-45YZ-ABCU"), null);
  assert.equal(parseLinkCode(42), null);
  assert.equal(parseLinkCode(null), null);
});

function linkCodes(now: () => number) {
  const f = fixture({});
  return { f, codes: new LinkCodesDO(f.ctx, {}, now) };
}

test("a code links once, to the phone that asked for it", async () => {
  const { codes } = linkCodes(() => 1_000);
  const { code, expiresAtMs } = await codes.createCode("0123456789ab");
  assert.equal(expiresAtMs, 1_000 + LINK_CODE_TTL_MS);
  assert.equal(await codes.takeCode(parseLinkCode(code)!), "0123456789ab");
  assert.equal(await codes.takeCode(parseLinkCode(code)!), null);
});

test("a code is refused once it has expired", async () => {
  let now = 1_000;
  const { codes } = linkCodes(() => now);
  const { code } = await codes.createCode("0123456789ab");
  now += LINK_CODE_TTL_MS;
  assert.equal(await codes.takeCode(parseLinkCode(code)!), null);
});

test("a phone holds one live code at a time, and an alarm clears the expired ones", async () => {
  let now = 1_000;
  const { f, codes } = linkCodes(() => now);
  const first = await codes.createCode("0123456789ab");
  await codes.createCode("ba9876543210");
  const second = await codes.createCode("0123456789ab");
  assert.equal(await codes.takeCode(parseLinkCode(first.code)!), null);
  assert.deepEqual(f.alarms, [1_000 + LINK_CODE_TTL_MS]);
  now += LINK_CODE_TTL_MS;
  await codes.createCode("aaaaaaaaaaaa");
  await codes.alarm();
  assert.deepEqual(f.alarms, [1_000 + LINK_CODE_TTL_MS, now + LINK_CODE_TTL_MS]);
  const stored = [...f.rows.keys()].sort();
  assert.equal(stored.filter((k) => k.startsWith("code:")).length, 1);
  assert.deepEqual(stored.filter((k) => k.startsWith("phone-code:")), ["phone-code:aaaaaaaaaaaa"]);
  assert.notEqual(second.code, first.code);
  now += LINK_CODE_TTL_MS;
  await codes.alarm();
  assert.equal(f.rows.size, 0);
  assert.equal(f.alarms.length, 2);
});

test("making a code never reads the codes other phones hold", async () => {
  const { f, codes } = linkCodes(() => 1_000);
  await codes.createCode("ba9876543210");
  f.trace.length = 0;
  await codes.createCode("0123456789ab");
  assert.equal(f.trace.some((entry) => Array.isArray(entry) && entry[0] === "list"), false);
});

test("stored codes are hashes, never the code the owner types", async () => {
  const { f, codes } = linkCodes(() => 1_000);
  const { code } = await codes.createCode("0123456789ab");
  assert.doesNotMatch(JSON.stringify([...f.rows.entries()]), new RegExp(parseLinkCode(code)!));
});

test("an account keeps the phones it linked, in order, once each, and a removal takes out only that phone", async () => {
  const f = fixture({});
  const owner = new OwnerDO(f.ctx, {});
  assert.deepEqual(await owner.listPhones(), []);
  await owner.addPhoneInPlaceOf("0123456789ab", null);
  await owner.addPhoneInPlaceOf("ba9876543210", null);
  await owner.addPhoneInPlaceOf("0123456789ab", null);
  assert.deepEqual(await owner.listPhones(), ["0123456789ab", "ba9876543210"]);
  await owner.removePhone("ffffffffffff");
  await owner.removePhone("0123456789ab");
  assert.deepEqual(await owner.listPhones(), ["ba9876543210"]);
});

test("an account holds at most ten phones", async () => {
  const owner = new OwnerDO(fixture({}).ctx, {});
  for (let i = 0; i < 10; i++) assert.deepEqual(await owner.addPhoneInPlaceOf(i.toString(16).padStart(12, "0"), null), { kind: "added", replaced: null });
  assert.deepEqual(await owner.addPhoneInPlaceOf("ffffffffffff", null), { kind: "full" });
  assert.deepEqual(await owner.addPhoneInPlaceOf("ffffffffffff", "000000000003"), { kind: "added", replaced: "000000000003" });
  assert.equal((await owner.listPhones()).length, 10);
  assert.ok(!(await owner.listPhones()).includes("000000000003"));
  assert.deepEqual(await owner.addPhoneInPlaceOf("eeeeeeeeeeee", "fffffffff000"), { kind: "full" });
});

test("an account may try only a few link codes an hour, each try reserved before its code is looked up", async () => {
  const f = fixture({});
  const owner = new OwnerDO(f.ctx, {});
  const start = 1_000_000;
  const tries = await Promise.all(Array.from({ length: 20 }, (_, i) => owner.reserveLinkTry(start + i)));
  assert.equal(tries.filter(Boolean).length, LINK_TRIES_MAX);
  assert.equal(await owner.reserveLinkTry(start + LINK_TRY_WINDOW_MS), true);
});

test("a successful link clears the account's tries", async () => {
  const f = fixture({});
  const owner = new OwnerDO(f.ctx, {});
  for (let i = 0; i < LINK_TRIES_MAX; i++) await owner.reserveLinkTry(1);
  await owner.addPhoneInPlaceOf("0123456789ab", null);
  assert.equal(await owner.reserveLinkTry(2), true);
});
