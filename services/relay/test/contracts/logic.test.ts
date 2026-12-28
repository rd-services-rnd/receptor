import { test } from "node:test";
import assert from "node:assert/strict";
import { isControlHost, parseBearer, isSameHex, sha256Hex } from "../../src/shared/logic.ts";

test("isControlHost matches only the control host under the zone, whatever the case or a :443 suffix", () => {
  assert.equal(isControlHost("api.receptorrelay.com", "receptorrelay.com", "api"), true);
  assert.equal(isControlHost(new URL("https://API.receptorrelay.com:443").hostname, "receptorrelay.com", "api"), true);
  for (const h of ["receptorrelay.com", "0123456789ab.receptorrelay.com", "t-1.receptorrelay.com", "a.api.receptorrelay.com", "api.receptorrelay.com.evil.com", "api.evil.com", "mcp.receptorrelay.com"]) {
    assert.equal(isControlHost(h, "receptorrelay.com", "api"), false, h);
  }
});

test("parseBearer", () => {
  const s = "a".repeat(64);
  assert.deepEqual(parseBearer(`Bearer 0123456789ab.${s}`), { id: "0123456789ab", secret: s });
  assert.equal(parseBearer(`Bearer 0123456789ab.${s.slice(1)}`), null);
  assert.equal(parseBearer(null), null);
  assert.equal(parseBearer(`Basic x`), null);
});

test("sha256Hex hashes, and isSameHex matches only the identical hash", async () => {
  const h = await sha256Hex("abc");
  assert.equal(h, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
  assert.ok(isSameHex(h, h));
  assert.ok(!isSameHex(h, h.replace("b", "c")));
  assert.ok(!isSameHex(h, h.slice(1)));
});
