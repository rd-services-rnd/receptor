import { test } from "node:test";
import assert from "node:assert/strict";
import { parseListing } from "../../src/phone/connection-listing.ts";
import { addPhoneFacts, buildSetRecord, type SetRecord } from "../../src/sets/set-record.ts";

const NOW_MS = 1_800_000_000_000;
const HOUR_MS = 3_600_000;
const undated = buildSetRecord("client", NOW_MS);
const own: SetRecord = { ...buildSetRecord("client", NOW_MS), signedInAtMs: NOW_MS - 5 * HOUR_MS, lastUsedAtMs: NOW_MS - 2 * HOUR_MS };
const facts = (signedInAtMs: number | null, lastUsedAtMs: number | null) => ({ client: null, signedInAtMs, lastUsedAtMs });
const times = ({ signedInAtMs, lastUsedAtMs }: SetRecord) => [signedInAtMs, lastUsedAtMs];

test("a phone never lowers a time, and one it doesn't know changes nothing", () => {
  assert.deepEqual(times(addPhoneFacts(own, facts(NOW_MS - 9 * HOUR_MS, NOW_MS - 9 * HOUR_MS), NOW_MS)), times(own));
  assert.deepEqual(addPhoneFacts(own, facts(null, null), NOW_MS), own);
  assert.deepEqual(times(addPhoneFacts(undated, facts(null, null), NOW_MS)), [null, null]);
});

test("a sign-in the relay saw keeps its own time when a phone is added later", () => {
  assert.deepEqual(times(addPhoneFacts(own, facts(NOW_MS - HOUR_MS, NOW_MS - HOUR_MS), NOW_MS)), [own.signedInAtMs, NOW_MS - HOUR_MS]);
});

test("a phone whose clock runs ahead can't date a connection in the future", () => {
  assert.deepEqual(times(addPhoneFacts(undated, facts(NOW_MS + HOUR_MS, NOW_MS + HOUR_MS), NOW_MS)), [NOW_MS, NOW_MS]);
});

test("a phone's list gives when each connection signed in, or was made when it doesn't say", () => {
  const ref = "a".repeat(32);
  const read = (item: object) => parseListing(JSON.stringify({ connections: [{ ref, ...item }] }))?.[0];
  assert.deepEqual(read({ client: "Claude", createdMs: 1, signedInMs: 2, lastGoodCallMs: 3 }), { ref, client: "Claude", signedInAtMs: 2, lastUsedAtMs: 3 });
  assert.deepEqual(read({ createdMs: 1, signedInMs: null, lastGoodCallMs: null }), { ref, client: null, signedInAtMs: 1, lastUsedAtMs: null });
  assert.deepEqual(read({ createdMs: "1", signedInMs: -2, lastGoodCallMs: 0.5 }), { ref, client: null, signedInAtMs: null, lastUsedAtMs: null });
});
