import { test } from "node:test";
import assert from "node:assert/strict";
import type { ApnsToken } from "../../src/phone/apns-token.ts";
import { makeApnsTestKeys, verifyJwt } from "../support/apns-keys.ts";
import { RelayWorld } from "./support/relay-world.ts";

test("the deployed object signs one APNs token for calls at once and keeps it when it restarts", async (t) => {
  const keys = await makeApnsTestKeys();
  const world = await RelayWorld.open({ vars: { APNS_TEAM_ID: "AB12CD34EF", APNS_KEY_ID: "1234567890", APNS_PRIVATE_KEY: keys.rawBase64 } });
  t.after(() => world.close());
  const getToken = () => world.callObject<ApnsToken>("APNS_TOKEN", "shared", "getOrSignToken");
  const [first, second] = await Promise.all([getToken(), getToken()]);
  await verifyJwt(first.token, keys.publicKey);
  assert.deepEqual(first, second);
  await world.restartObject("APNS_TOKEN", "shared");
  assert.deepEqual(await getToken(), first);
});
