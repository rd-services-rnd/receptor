import { parsePhoneConnections } from "../../src/api/phone-answers.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { HEALTH_PATH } from "../../src/gateway/gateway-path.ts";
import { RelayRefusalKind } from "../../src/phone/phone-status.ts";
import { HEALTH_CONTRACT } from "../../src/owner/health-contract.ts";

const health = JSON.parse(readFileSync(new URL("../../../../protocol/health.json", import.meta.url), "utf8")) as {
  route: { method: string; path: string };
  connectionFields: string[];
  signInFields: string[];
  signInStates: string[];
  endsSoonDays: number;
  phoneRefusals: string[];
  relayRefusals: string[];
};

test("the relay's health path and its own refusal kinds are exactly those in the protocol file", () => {
  assert.deepEqual(health.route, { method: "GET", path: HEALTH_PATH });
  assert.deepEqual([...health.relayRefusals].sort(), Object.values(RelayRefusalKind).sort());
});

test("the dashboard reads exactly the health fields, states and reasons in the protocol file", () => {
  for (const state of health.signInStates) {
    const phone = { ref: "agent", name: "Agent", isPaused: false, signIn: { state } };
    const parsed = parsePhoneConnections(JSON.stringify({ connections: [phone] }));
    assert.ok(parsed);
    const [connection] = parsed;
    assert.equal(connection.signIn.state, state);
    assert.deepEqual(Object.keys(connection), health.connectionFields);
    assert.deepEqual(Object.keys(connection.signIn), health.signInFields);
  }
  assert.deepEqual(Object.keys(HEALTH_CONTRACT.reasonText).sort(), [...health.phoneRefusals].sort());
});
