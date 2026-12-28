import { test } from "node:test";
import assert from "node:assert/strict";
import { parseActivityPage, parsePhoneConnections } from "../../src/api/phone-answers.ts";

const LAST_DATE_MS = 8.64e15;

function readTimes(ms: unknown) {
  const connection = { ref: "a".repeat(32), name: "Claude", isPaused: false, lastGoodCallMs: ms, lastRefusal: { atMs: ms, reason: "paused" } };
  const connections = parsePhoneConnections(JSON.stringify({ connections: [connection] }));
  assert.ok(connections);
  return { lastGoodCallMs: connections[0].lastGoodCallMs, refusedAtMs: connections[0].lastRefusal?.atMs ?? null };
}

test("a connection keeps the times a date can show and drops the rest", () => {
  for (const ms of [1, 1_800_000_000_000, LAST_DATE_MS]) assert.deepEqual(readTimes(ms), { lastGoodCallMs: ms, refusedAtMs: ms });
  for (const ms of [LAST_DATE_MS + 1, 1.5, 0, -1, "1", null]) assert.deepEqual(readTimes(ms), { lastGoodCallMs: null, refusedAtMs: null }, String(ms));
});

test("an activity page with a time no date can show is unreadable", () => {
  const readPage = (ts: number) => parseActivityPage(JSON.stringify({ entries: [{ seq: 1, ts, action: "exec" }] }));
  assert.equal(readPage(LAST_DATE_MS)?.entries[0].ts, LAST_DATE_MS);
  assert.equal(readPage(LAST_DATE_MS + 1), null);
});
