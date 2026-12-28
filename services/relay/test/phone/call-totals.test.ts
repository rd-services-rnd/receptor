import assert from "node:assert/strict";
import { test } from "node:test";
import { GatewayPurpose } from "../../src/gateway/gateway-frame.ts";
import { recordCallTotal } from "../../src/phone/call-totals.ts";
import { CallEnd, type EndedCall } from "../../src/phone/connection-records.ts";

const call = { id: "0".repeat(32), purpose: GatewayPurpose.DeviceSet, end: CallEnd.Answered, startedAtMs: 0, firstFrameAtMs: null } as EndedCall;

test("one answered call in ten is counted, with the weight of ten, and every failure is counted once", () => {
  const weights: number[] = [];
  const totals: AnalyticsEngineDataset = { writeDataPoint: (point) => { weights.push(point!.doubles![0]); } };
  for (let i = 0; i < 100; i++) recordCallTotal(totals, call, null, 10, () => i / 100);
  assert.deepEqual(weights, Array.from({ length: 10 }, () => 10));
  recordCallTotal(totals, { ...call, end: CallEnd.Failed }, null, 10, () => 0.99);
  assert.equal(weights.at(-1), 1);
});

test("a relay with no totals, or whose totals can't be written, still ends the call", () => {
  assert.doesNotThrow(() => recordCallTotal(undefined, call, null, 10, () => 0));
  assert.doesNotThrow(() => recordCallTotal({ writeDataPoint: () => { throw new Error("full"); } }, call, null, 10, () => 0));
});
