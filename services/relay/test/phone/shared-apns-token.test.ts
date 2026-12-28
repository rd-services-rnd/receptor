import { test } from "node:test";
import assert from "node:assert/strict";
import { APNS_TOKEN_TTL_MS } from "../../src/phone/apns-token.ts";
import { makeApnsTestKeys, verifyJwt } from "../support/apns-keys.ts";
import { ApnsTokenDO, fixture } from "../support/durable-objects.ts";

const APPLE_MIN_REFRESH_MS = 20 * 60_000;
const APPLE_MAX_AGE_MS = 60 * 60_000;

async function setup() {
  const keys = await makeApnsTestKeys();
  const clock = { nowMs: 1_700_000_000_900 };
  const env = { APNS_TEAM_ID: "AB12CD34EF", APNS_KEY_ID: "1234567890", APNS_TOPIC: "app.receptor.ios", APNS_PRIVATE_KEY: keys.rawBase64 };
  const storage = fixture({});
  const start = (changes = {}) => new ApnsTokenDO(storage.ctx as never, { ...env, ...changes } as never, () => clock.nowMs);
  return { keys, clock, start, rows: storage.rows };
}

test("every phone gets the same signed APNs token, across restarts and calls at once, until it is 50 minutes old", async () => {
  const { keys, clock, start } = await setup();
  const object = start();
  const [first, second] = await Promise.all([object.getOrSignToken(), object.getOrSignToken()]);
  assert.ok(first);
  assert.deepEqual(first, second);
  assert.deepEqual(await verifyJwt(first.token, keys.publicKey), {
    header: { alg: "ES256", kid: "1234567890" }, payload: { iss: "AB12CD34EF", iat: 1_700_000_000 },
  });
  clock.nowMs += APNS_TOKEN_TTL_MS - 1;
  assert.deepEqual(await start().getOrSignToken(), first);
  clock.nowMs += 1;
  const renewed = await start().getOrSignToken();
  assert.notEqual(renewed?.token, first.token);
  assert.equal(renewed?.issuedAtMs, clock.nowMs);
});

test("the token is renewed between Apple's 20 and 60 minute limits", () => {
  assert.ok(APNS_TOKEN_TTL_MS > APPLE_MIN_REFRESH_MS && APNS_TOKEN_TTL_MS < APPLE_MAX_AGE_MS);
});

test("a new signing key replaces the stored token at once, and a missing key gives none", async () => {
  const { start } = await setup();
  const first = await start().getOrSignToken();
  const other = await makeApnsTestKeys();
  const renewed = await start({ APNS_KEY_ID: "0987654321", APNS_PRIVATE_KEY: other.rawBase64 }).getOrSignToken();
  assert.notEqual(renewed?.token, first?.token);
  await verifyJwt(renewed!.token, other.publicKey);
  assert.equal(await start({ APNS_TEAM_ID: "", APNS_KEY_ID: "", APNS_PRIVATE_KEY: "" }).getOrSignToken(), null);
});
