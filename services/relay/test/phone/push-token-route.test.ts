import { test } from "node:test";
import assert from "node:assert/strict";
import { buildWorld, phoneId, phoneSecret, worker } from "../support/gateway-world.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { ApnsEnvironment, PUSH_TOKEN_PATH } from "../../src/phone/push-token.ts";

const VALID_TOKEN = "A".repeat(64);
const VALID_BODY = {
  platform: "ios",
  apnsToken: VALID_TOKEN,
  apnsEnv: ApnsEnvironment.Sandbox,
  bundleId: "app.receptor.ios",
};

function putPushToken(authorization: string | null, body: unknown): Request {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (authorization !== null) headers.Authorization = authorization;
  return new Request(`https://api.example.test${PUSH_TOKEN_PATH}`, {
    method: "PUT",
    headers,
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

function deletePushToken(authorization: string | null): Request {
  const headers: Record<string, string> = {};
  if (authorization !== null) headers.Authorization = authorization;
  return new Request(`https://api.example.test${PUSH_TOKEN_PATH}`, { method: "DELETE", headers });
}

test("PUT and DELETE /v1/phone/push-token require a valid phone bearer and secret", async () => {
  const { env } = await buildWorld();
  const wrongSecret = `Bearer ${phoneId}.${"ff".repeat(32)}`;
  for (const auth of [null, "Bearer bad", "Basic abc", wrongSecret]) {
    const putRes = await worker.fetch(putPushToken(auth, VALID_BODY), env as never);
    assert.equal(putRes.status, 401);
    assert.equal(await putRes.text(), "Unknown phone");
    const delRes = await worker.fetch(deletePushToken(auth), env as never);
    assert.equal(delRes.status, 401);
    assert.equal(await delRes.text(), "Unknown phone");
  }
});

test("PUT /v1/phone/push-token rejects invalid JSON or malformed bodies with 400 bad_push_token", async () => {
  const { env, phoneRows } = await buildWorld();
  const auth = `Bearer ${phoneId}.${phoneSecret}`;
  const badBodies: unknown[] = [
    "{not-json",
    null,
    {},
  ];
  for (const body of badBodies) {
    const res = await worker.fetch(putPushToken(auth, body), env as never);
    assert.equal(res.status, 400);
    assert.deepEqual(await res.json(), { error: "bad_push_token" });
  }
  assert.equal(phoneRows.rows.has(StorageKey.PushToken), false);
});

test("PUT and DELETE /v1/phone/push-token save, normalise, idempotently clear, and retire on phone delete", async () => {
  const { env, phoneRows } = await buildWorld();
  const auth = `Bearer ${phoneId}.${phoneSecret}`;
  const putRes = await worker.fetch(putPushToken(auth, VALID_BODY), env as never);
  assert.equal(putRes.status, 204);
  assert.deepEqual(phoneRows.rows.get(StorageKey.PushToken), {
    platform: "ios",
    apnsToken: VALID_TOKEN.toLowerCase(),
    apnsEnv: ApnsEnvironment.Sandbox,
    bundleId: "app.receptor.ios",
  });

  phoneRows.rows.set(StorageKey.PushWake, { lastBackgroundMs: 1000, lastAlertMs: null });
  const del1 = await worker.fetch(deletePushToken(auth), env as never);
  assert.equal(del1.status, 204);
  assert.equal(phoneRows.rows.has(StorageKey.PushToken), false);
  assert.equal(phoneRows.rows.has(StorageKey.PushWake), false);

  const del2 = await worker.fetch(deletePushToken(auth), env as never);
  assert.equal(del2.status, 204);

  assert.equal((await worker.fetch(putPushToken(auth, VALID_BODY), env as never)).status, 204);
  const retireRes = await worker.fetch(
    new Request("https://api.example.test/v1/phone", { method: "DELETE", headers: { Authorization: auth } }),
    env as never,
  );
  assert.equal(retireRes.status, 204);
  assert.equal((await worker.fetch(putPushToken(auth, VALID_BODY), env as never)).status, 401);
  assert.equal((await worker.fetch(deletePushToken(auth), env as never)).status, 401);
});
