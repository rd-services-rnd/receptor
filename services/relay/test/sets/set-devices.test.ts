import { CONNECTION_REF_FIELD } from "../../src/sets/set-phone.ts";
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { ids, signedIn } from "../support/set-world.ts";
import { PLATFORM_HEADER } from "../../src/phone/phone-status.ts";
import { DEVICE_STATUSES } from "../../src/sets/set-devices.ts";

test("only exact listing commands run locally with an approved selector, even for an offline device", async () => {
  const { frames, exec, state } = await signedIn(2, 10);
  state.offline.add(ids[1]);
  const file = new URL("../../../../protocol/device-sets.json", import.meta.url);
  const contract = JSON.parse(readFileSync(file, "utf8"));
  assert.equal(CONNECTION_REF_FIELD, contract.gateway.connectionRefField);
  assert.equal(PLATFORM_HEADER, contract.gateway.platformHeader);
  assert.deepEqual(DEVICE_STATUSES, contract.listing.statuses);
  const devices = [
    { device: "work-phone", name: "Work phone", os: "android", status: "online" },
    { device: "tablet", name: "Tablet", os: "ios", status: "offline" },
  ];
  const json = (await (await exec("tablet", "receptor devices --json")).json()).result;
  assert.deepEqual(JSON.parse(json.structuredContent.output), { devices });
  assert.equal(json.isError, false);
  const plain = (await (await exec("work-phone", "receptor devices")).json()).result;
  assert.match(plain.content[0].text, /tablet\tTablet\tios\toffline/);
  assert.equal((await (await exec(undefined, "receptor devices")).json()).result.isError, true);
  const offline = await exec("tablet");
  assert.equal(offline.status, 200);
  const { result } = await offline.json();
  assert.equal(result.isError, true);
  assert.equal(result.structuredContent.exit_code, 69);
  assert.equal(result.structuredContent.reason, "device-offline");
  assert.deepEqual(result.structuredContent.devices, devices);
  assert.equal(frames.length, 0);
  state.expires = 900;
  for (const cmd of [" receptor devices", "receptor devices --json\n", "receptor devices; pwd", "receptor  devices"]) {
    assert.equal(await (await exec("work-phone", cmd)).text(), "phone response");
    assert.equal(JSON.parse(frames.at(-1)!.frame.body).params.arguments.cmd, cmd);
  }
});

test("a phone that drops out or signs out cannot cause a fallback or a set-wide authentication error", async () => {
  const { frames, exec, state } = await signedIn();
  for (const status of [503, 401]) {
    state.status = status;
    const reply = await exec("tablet");
    assert.equal(reply.status, 200);
    const { result } = await reply.json();
    assert.equal(result.structuredContent.reason, status === 401 ? "device-signed-out" : "device-offline");
    if (status === 401) assert.equal(result.structuredContent.devices[1].status, "signed_out");
  }
  assert.deepEqual(frames.map(f => f.id), [ids[1], ids[1]]);
});
