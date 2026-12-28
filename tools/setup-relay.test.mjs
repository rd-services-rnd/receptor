import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash, createPublicKey } from "node:crypto";
import { mkdtempSync, readFileSync, rmSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const script = fileURLToPath(new URL("setup-relay.mjs", import.meta.url));
const host = "relay.example";

for (const mode of ["key", "none"]) test(mode + " keeps credentials off the terminal and pins the signing key", (t) => {
  const root = mkdtempSync(join(tmpdir(), "relay-test-"));
  t.after(() => rmSync(root, { recursive: true }));
  const run = (...args) => spawnSync(process.execPath, [script, ...args], { env: { HOME: root, PATH: "" }, encoding: "utf8" });
  const read = (name) => {
    const path = join(root, ".receptor", host, name);
    assert.equal(statSync(path).mode & 0o777, 0o600);
    return readFileSync(path, "utf8").trim();
  };
  for (const bad of ["https://relay.example", "relay.example/path", "../other", "localhost", "relay.example:8443"]) {
    assert.notEqual(run(bad).status, 0);
  }
  const result = run(host, ...(mode === "key" ? [] : [mode]));
  assert.equal(result.status, 0);
  const env = JSON.parse(read("bindings.json"));
  assert.equal(env.OWNER_AUTH, mode);
  assert.equal(env.PUBLIC_HOST, host);
  assert.equal(typeof env.DEVICE_SET_KEY, "string");
  assert.equal(Buffer.from(env.DEVICE_SET_KEY, "base64url").length, 32);
  assert.notEqual(env.DEVICE_SET_KEY, env.GATEWAY_ROUTE_KEY);
  const key = read(mode === "key" ? "owner-key" : "setup-key");
  assert.match(key, /^[0-9a-f]{64}$/);
  assert.equal(env[mode === "key" ? "OWNER_KEY_HASH" : "SETUP_KEY_HASH"], createHash("sha256").update(key).digest("hex"));
  const publicKey = createPublicKey({ key: Buffer.from(env.RELAY_NARROW_KEY, "base64"), format: "der", type: "pkcs8" }).export({ format: "der", type: "spki" });
  assert.equal(publicKey.toString("base64"), env.RELAY_PUBLIC_KEY);
  assert.equal(read("link"), "app.receptor.broker://relay/v1/" + host + "/" + publicKey.toString("base64url"));
  for (const secret of [key, env.RELAY_NARROW_KEY, env.GATEWAY_ROUTE_KEY, env.DEVICE_SET_KEY].filter(Boolean)) {
    assert.equal((result.stdout + result.stderr).includes(secret), false);
  }
  assert.notEqual(run(host).status, 0);
  assert.equal(JSON.parse(read("bindings.json")).RELAY_PUBLIC_KEY, env.RELAY_PUBLIC_KEY);
});
