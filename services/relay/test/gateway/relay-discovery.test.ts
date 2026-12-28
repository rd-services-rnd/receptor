import { test } from "node:test";
import assert from "node:assert/strict";
import { buildWorld, routeKey, selfHosted, worker } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { NARROW_TEST_VECTOR as vector } from "../support/narrow-vector.ts";
import { makeNarrowTestKeys } from "../support/narrow-keys.ts";
import protocol from "../../../../protocol/relay.json";

const host = "relay.owner.workers.dev";
const origin = "https://" + host;
const path = "/.well-known/receptor-relay";
const settings = {
  PUBLIC_HOST: host,
  GATEWAY_ROUTE_KEY: routeKey,
  RELAY_NARROW_KEY: vector.privateKeyText,
  RELAY_PUBLIC_KEY: vector.publicKeyText,
};

function discover(url = origin + path, env: Record<string, unknown> = settings, method = "GET") {
  return selfHosted.fetch(new Request(url, { method, headers: { "X-Forwarded-Host": "other.example" } }), env as never);
}

test("the hosted gateway keeps its missing route even with a public key binding", async () => {
  const { env } = await buildWorld();
  const reply = await worker.fetch(new Request(GATEWAY_ORIGIN + path), { ...env, RELAY_PUBLIC_KEY: vector.publicKeyText } as never);
  assert.equal(reply.status, 404);
  assert.equal(await reply.text(), "Not found");
});

test("the single host publishes only its canonical origin, version and verification key", async () => {
  assert.equal(protocol.discovery.path, path);
  const reply = await discover();
  assert.equal(reply.status, 200);
  assert.equal(reply.headers.get("Cache-Control"), "no-store");
  assert.equal(reply.headers.get("Content-Type"), "application/json");
  const body = await reply.json() as Record<string, unknown>;
  assert.deepEqual(Object.keys(body), protocol.discovery.fields);
  assert.deepEqual(body, { version: 1, origin, publicKey: vector.publicKeyText });
});

test("discovery refuses a different origin, query or method", async () => {
  for (const url of ["http://" + host + path, "https://other.example" + path, origin + ":8443" + path, origin + path + "?host=other"]) {
    assert.equal((await discover(url)).status, 404);
  }
  assert.equal((await discover(undefined, settings, "POST")).status, 404);
});

test("no document is served with an absent, private, malformed or mismatched key", async () => {
  for (const RELAY_PUBLIC_KEY of [undefined, vector.privateKeyText, "invalid", vector.publicKeyText.slice(0, -4) + "AA=="]) {
    assert.equal((await discover(undefined, { ...settings, RELAY_PUBLIC_KEY })).status, 503);
  }
  for (const RELAY_NARROW_KEY of [undefined, (await makeNarrowTestKeys()).privateKeyText]) {
    assert.equal((await discover(undefined, { ...settings, RELAY_NARROW_KEY })).status, 503);
  }
});
