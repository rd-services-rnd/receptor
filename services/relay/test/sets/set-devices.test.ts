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
  const advice = result.structuredContent[contract.adviceField];
  assert.equal(advice, "Nothing ran. Ask the owner to open Receptor on tablet or tap its notification, then ask tablet again. Don't use another device instead unless the owner says so.");
  assert.ok(result.content[0].text.includes(advice));
  assert.deepEqual(result.structuredContent.devices, devices);
  assert.equal(frames.length, 0);
  state.expires = 900;
  for (const cmd of [" receptor devices", "receptor devices --json\n", "receptor devices; pwd", "receptor  devices"]) {
    assert.equal(await (await exec("work-phone", cmd)).text(), "phone response");
    assert.equal(JSON.parse(frames.at(-1)!.frame.body).params.arguments.cmd, cmd);
  }
});

test("an iPhone that refuses or signs out ran nothing, and never causes a fallback or a set-wide authentication error", async () => {
  const { frames, exec, state } = await signedIn();
  for (const [status, reason, advice] of [[503, "wake_timeout", "Ask the owner to open Receptor on tablet or tap its notification, then ask tablet again."], [401, "device-signed-out", "Ask the owner to connect tablet again."]] as const) {
    state.status = status;
    const reply = await exec("tablet");
    assert.equal(reply.status, 200);
    const { structuredContent } = (await reply.json()).result;
    assert.equal(structuredContent.reason, reason);
    assert.equal(structuredContent.advice, `Nothing ran. ${advice} Don't use another device instead unless the owner says so.`);
    assert.equal(structuredContent.devices?.[1].status, status === 401 ? "signed_out" : undefined);
  }
  assert.deepEqual(frames.map(f => f.id), [ids[1], ids[1]]);
});

test("a call that broke on the phone may have run, so the AI app is told to check first", async () => {
  const { frames, exec, state } = await signedIn();
  for (const device of ["work-phone", "tablet"]) {
    state.status = 500;
    const { isError, content, structuredContent } = (await (await exec(device)).json()).result;
    const advice = `This was sent to ${device}, but no answer came back. It may have run. Check Activity on ${device} before repeating it.`;
    assert.equal(isError, true);
    assert.deepEqual(structuredContent, { exit_code: 124, reason: "outcome_unknown", advice, output: advice });
    assert.equal(content[0].text, `outcome_unknown\n${advice}\n[exit 124]`);
  }
  assert.deepEqual(frames.map(f => f.id), [ids[0], ids[1]]);
});
