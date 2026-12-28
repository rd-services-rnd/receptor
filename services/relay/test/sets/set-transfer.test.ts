import { readFileSync } from "node:fs";
import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath } from "../../src/api/owner-api.ts";
import { GATEWAY_ORIGIN as origin } from "../support/owner-jwt.ts";
import { ids, signedIn } from "../support/set-world.ts";
import { routeKey, worker } from "../support/gateway-world.ts";
import { buildRoutedValue } from "../../src/gateway/gateway-route.ts";
import { TRANSFER_HEADER, TRANSFER_PATH } from "../../src/sets/set-transfer.ts";

test("only the named member can stream the source file and removal invalidates the link", async () => {
  const { transfer } = JSON.parse(readFileSync(new URL("../../../../protocol/device-sets.json", import.meta.url), "utf8"));
  assert.equal(transfer.path, TRANSFER_PATH);
  assert.equal(transfer.proof, TRANSFER_HEADER);
  const { exec, env, frames, get, stores } = await signedIn();
  await (await exec("work-phone", "pwd", { [TRANSFER_HEADER]: "forged" })).text();
  await (await exec("tablet")).text();
  const [source, target] = frames.map(f => f.frame.headers[TRANSFER_HEADER]);
  const raw = origin + "/f/" + await buildRoutedValue(ids[0], "hidden", routeKey) + "/my%20notes";
  const bind = (proof: string, device = "tablet", url = raw) => worker.fetch(new Request(origin + TRANSFER_PATH, {
    method: "POST", headers: { [TRANSFER_HEADER]: proof }, body: new URLSearchParams({ device, url }),
  }), env);
  const read = (link: string, proof: string) => worker.fetch(new Request(link, { headers: { [TRANSFER_HEADER]: proof } }), env);
  for (const denied of [bind(target), bind("forged"), bind(source, "all"), bind(source, "work-phone"),
    bind(source, "tablet", raw.replace(origin, "https://other.example"))]) assert.equal((await denied).status, 404);
  const response = await bind(source);
  assert.equal(response.status, 200);
  const link = await response.text();
  assert.ok(link.startsWith(origin + TRANSFER_PATH));
  assert.ok(!link.includes("hidden"));
  for (const proof of ["", "forged", source]) assert.equal((await read(link, proof)).status, 404);
  assert.equal(frames.length, 2);
  const [set] = stores.keys();
  const member = { agentId: set, phoneId: ids[1] };
  assert.equal((await get(ApiPath.RenameAgentPhone, JSON.stringify({ ...member, device: "renamed" }))).status, 200);
  const original = env.DEVICE_SET_KEY;
  env.DEVICE_SET_KEY = "A".repeat(43);
  assert.equal((await read(link, target)).status, 404);
  assert.equal((await bind(source)).status, 404);
  env.DEVICE_SET_KEY = original;
  const download = await read(link, target);
  assert.equal(download.headers.get(transfer.source), "work-phone");
  assert.equal(download.headers.get(transfer.filename), "my%20notes");
  assert.equal(await download.text(), "source bytes");
  assert.equal(frames[2].id, ids[0]);
  assert.equal(frames[2].frame.path, "/f/hidden/my%20notes");
  assert.equal(frames[2].frame.headers[TRANSFER_HEADER], undefined);
  assert.equal((await get(ApiPath.RemoveAgentPhone, JSON.stringify(member))).status, 200);
  assert.equal((await read(link, target)).status, 404);
  assert.equal(frames.length, 3);
  delete env.DEVICE_SET_KEY;
  assert.equal((await bind(source)).status, 405);
});
