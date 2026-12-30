import assert from "node:assert/strict";
import { test } from "node:test";
import { linkAccountPhone } from "../../src/owner/owner-phone.ts";
import { additionWorld, buildPhoneLocation, moveClock, NEW, OLD, OTHER } from "../support/phone-addition-world.ts";
import { ids, OWNER } from "../support/set-world.ts";

const DAY_MS = 86_400_000;

test("a phone adds itself, and the AI app reaches it without signing in again", async () => {
  const world = await additionWorld();
  const started = await world.start();
  assert.deepEqual(world.frames, []);
  assert.deepEqual(await world.listPhones(), ["work-phone", "tablet"]);
  assert.deepEqual(await world.finish(started), { device: "old" });
  assert.deepEqual(world.frames.map(({ id, frame }) => [id, frame.path]), [[NEW, "/token"]]);
  assert.deepEqual(await world.listPhones(), ["work-phone", "tablet", "old"]);
  assert.equal(await (await world.exec("old")).text(), "phone response");
  assert.equal(await (await world.exec("work-phone")).text(), "phone response");
  assert.deepEqual(world.endings, []);
});

test("replacing a phone adds this one and ends only the other, in that connection only", async () => {
  const world = await additionWorld();
  const [first] = world.stores.keys();
  const other = await world.connectAnotherApp();
  const started = await world.start("work-phone");
  assert.deepEqual(await world.listPhones(), ["work-phone", "tablet"]);
  assert.deepEqual(world.endings, []);
  assert.deepEqual(await world.finish(started), { device: "old" });
  assert.deepEqual(await world.listPhones(), ["tablet", "old"]);
  assert.deepEqual(world.endings, [{ id: OLD, ref: "agent" + OLD, kind: "revoke" }]);
  assert.notEqual(other, first);
  assert.deepEqual(await world.listPhones(other), ["work-phone", "tablet"]);
  assert.ok((await world.env.OWNER.get(OWNER).listPhones()).includes(OLD));
  world.frames.length = 0;
  assert.match(await (await world.exec("work-phone")).text(), /Devices: tablet, old/);
  assert.deepEqual(world.frames, []);
});

test("replacing the only phone never signs the AI app out", async () => {
  const world = await additionWorld(ids, 1);
  assert.deepEqual(await world.finish(await world.start("work-phone")), { device: "old" });
  assert.deepEqual(await world.listPhones(), ["old"]);
  assert.equal(await (await world.exec("old")).text(), "phone response");
});

test("a phone with the replaced phone's name keeps its handle", async () => {
  const world = await additionWorld();
  assert.equal(world.set.rename(OWNER, OLD, "old"), "renamed");
  assert.deepEqual(await world.finish(await world.start("old")), { device: "old" });
  assert.deepEqual(await world.listPhones(), ["tablet", "old"]);
});

test("adding a phone ends the wait of a connection that lost its only one", async (t) => {
  const pass = moveClock(t);
  const world = await additionWorld([OLD, OTHER], 1);
  await linkAccountPhone(world.env, OWNER, NEW, { kind: "replace", phoneId: OLD }, true);
  assert.deepEqual(await world.listPhones(), []);
  assert.deepEqual(await world.finish(await world.start()), { device: "old" });
  pass(DAY_MS);
  await world.set.alarm();
  assert.deepEqual(await world.listPhones(), ["old"]);
});

test("a phone that was signed out joins again under the name it had", async () => {
  const world = await additionWorld();
  world.set.rename(OWNER, OTHER, "sofa");
  await world.signPhoneOut("sofa");
  assert.deepEqual((await world.set.roster())!.members.map(({ device, signedOut }) => [device, signedOut]), [["work-phone", false], ["sofa", true]]);
  const { reply } = await world.requestStart(undefined, { phone: OTHER });
  assert.deepEqual(await world.finish(reply, { phone: OTHER }), { device: "sofa" });
  assert.equal(await (await world.exec("sofa")).text(), "phone response");
});

test("what another phone read still counts for the phone that joins", async () => {
  const world = await additionWorld();
  world.state.report = true;
  await world.exec("work-phone", "receptor status");
  assert.deepEqual(await world.finish(await world.start("work-phone")), { device: "old" });
  world.frames.length = 0;
  await world.exec("old", "receptor status");
  assert.equal(world.frames[0].frame.headers["x-receptor-read-on"], "work-phone");
});

test("the request the phone opens is its own, with nothing about a number", async () => {
  const world = await additionWorld();
  const { status, headers, reply } = await world.requestStart();
  assert.equal(status, 200);
  assert.equal(headers.get("cache-control"), "no-store");
  assert.deepEqual(Object.keys(reply).sort(), ["authorizeQuery", "expiresAtMs", "ticket"]);
  assert.deepEqual([...new URLSearchParams(reply.authorizeQuery).keys()].sort(), ["client_id", "code_challenge", "code_challenge_method", "redirect_uri", "resource", "response_type", "state"]);
  assert.equal(new URL(buildPhoneLocation(reply)).origin, "https://client.example");
});

test("a signed-out phone that replaces another also serves the sign-ins only the other did", async () => {
  const world = await additionWorld();
  const computer = await world.connectAnotherComputer([OLD]);
  await world.signPhoneOut("tablet");
  const { reply } = await world.requestStart("work-phone", { phone: OTHER });
  assert.deepEqual(await world.finish(reply, { phone: OTHER }), { device: "tablet" });
  assert.deepEqual(world.set.findSummary(OWNER)!.signIns.map(({ phoneIds }) => phoneIds), [[OTHER], [OTHER]]);
  assert.equal(await (await world.exec("tablet")).text(), "phone response");
  assert.equal(await (await world.exec("tablet", "pwd", computer)).text(), "phone response");
});

test("a signed-out phone that joins again without replacing keeps to its own sign-ins", async () => {
  const world = await additionWorld();
  await world.connectAnotherComputer([OLD]);
  await world.signPhoneOut("tablet");
  const { reply } = await world.requestStart(undefined, { phone: OTHER });
  assert.deepEqual(await world.finish(reply, { phone: OTHER }), { device: "tablet" });
  assert.deepEqual(world.set.findSummary(OWNER)!.signIns.map(({ phoneIds }) => phoneIds), [[OLD, OTHER], [OLD]]);
});

test("a phone the dashboard adds in the same moment keeps the access it gave last", async () => {
  const world = await additionWorld();
  const started = await world.start("work-phone");
  world.interruptPhone(() => world.addOnDashboard(NEW));
  assert.deepEqual(await world.finish(started), { device: "old" });
  assert.deepEqual(await world.listPhones(), ["tablet", "old"]);
  assert.deepEqual(world.endings.map(({ id }) => id), [OLD]);
  assert.equal(await (await world.exec("old")).text(), "phone response");
});
