import assert from "node:assert/strict";
import { test } from "node:test";
import { ApiPath } from "../../src/api/owner-api.ts";
import { ACCOUNT_PHONES_MAX } from "../../src/owner/account-phones.ts";
import { GRANT_LIFETIME_MS } from "../../src/sets/set-record.ts";
import { UNCOUNTED_PER_MINUTE, UncountedRequest } from "../../src/usage/uncounted-requests.ts";
import { type AdditionWorld, additionWorld, buildPhoneLocation, moveClock, NEW, OLD, OTHER, type Started } from "../support/phone-addition-world.ts";
import { OWNER } from "../support/set-world.ts";

const SECOND_ACCOUNT = "user_owner2";

async function assertUnchanged(world: AdditionWorld): Promise<void> {
  assert.deepEqual(await world.listPhones(), ["work-phone", "tablet"]);
  assert.deepEqual(world.endings.filter(({ id }) => id !== NEW), []);
  assert.equal(await (await world.exec("work-phone")).text(), "phone response");
}

const readQuestions = ({ stores, agentId }: AdditionWorld): unknown => stores.get(agentId)!.rows.get("questions");

async function disconnect(world: AdditionWorld): Promise<void> {
  assert.equal((await world.get(ApiPath.DisconnectAgents, JSON.stringify({ agentIds: [world.agentId] }))).status, 200);
}

function signAppOut({ state, exec }: AdditionWorld): Promise<Response> {
  state.status = 401;
  state.tokenStatus = 401;
  return exec("work-phone").then(() => exec("tablet"));
}

function fillConnection({ stores, agentId }: AdditionWorld): void {
  const { rows } = stores.get(agentId)!;
  const stored = rows.get("set") as { members: Record<string, unknown>[] };
  const members = Array.from({ length: ACCOUNT_PHONES_MAX }, (_, n) => stored.members[n] ?? { ...stored.members[0], phoneId: "0000000001" + (10 + n), device: "phone-" + n, membership: n.toString(16).padStart(32, "0") });
  rows.set("set", { ...stored, members });
}

test("a start is refused when the phone can't join, and says why", async () => {
  const read = async (prepare: (world: AdditionWorld) => unknown, replaces?: string, from?: { phone?: string; agent?: string }) => {
    const world = await additionWorld();
    await prepare(world);
    const { status, reply } = await world.requestStart(replaces, from);
    return [status, reply.error];
  };
  assert.deepEqual(await read(() => {}, undefined, { agent: "f".repeat(32) }), [410, "agent_gone"]);
  assert.deepEqual(await read(() => {}, undefined, { agent: "nonsense" }), [410, "agent_gone"]);
  assert.deepEqual(await read(disconnect), [410, "agent_gone"]);
  assert.deepEqual(await read(signAppOut), [409, "signed_out"]);
  assert.deepEqual(await read(() => {}, undefined, { phone: OTHER }), [409, "already_added"]);
  assert.deepEqual(await read(() => {}, "tablet", { phone: OTHER }), [409, "already_added"]);
  assert.deepEqual(await read(() => {}, "someone-else"), [409, "unknown_device"]);
  assert.deepEqual(await read(fillConnection), [409, "full"]);
  assert.deepEqual(await read(fillConnection, "work-phone"), [200, undefined]);
  assert.deepEqual(await read(({ state }) => { state.named = false; }), [409, "update_needed"]);
  assert.deepEqual(await read(({ state }) => { state.offline = new Set([NEW]); }), [429, "try_later"]);
  assert.deepEqual(await read(({ me }) => { me.accountId = null; }), [403, "not_linked"]);
  assert.deepEqual(await read(({ env }) => { env.OWNER.get(OWNER).isBlocked = () => true; }), [403, "not_linked"]);
  assert.deepEqual(await read(({ me }) => { me.accountId = SECOND_ACCOUNT; }), [410, "agent_gone"]);
});

test("only a phone's own secret starts or finishes an addition, never what an AI app holds", async () => {
  const world = await additionWorld();
  const started = await world.start();
  const answer = { ticket: started.ticket, location: buildPhoneLocation(started) };
  for (const secret of ["b".repeat(64), world.tokens.access_token, ""]) {
    assert.equal((await world.post(world.agentId + "/addition", {}, NEW, secret)).status, 401);
    assert.equal((await world.post(world.agentId + "/addition/finish", answer, NEW, secret)).status, 401);
  }
  await assertUnchanged(world);
});

test("a body of the wrong shape changes nothing", async () => {
  const world = await additionWorld();
  for (const body of [[], { replaces: 1 }, { replaces: ["work-phone"] }]) assert.equal((await world.post(world.agentId + "/addition", body, NEW)).status, 400);
  for (const body of [{}, { ticket: "a" }, { ticket: 1, location: "b" }]) assert.equal((await world.post(world.agentId + "/addition/finish", body, NEW)).status, 400);
  await assertUnchanged(world);
});

test("a ticket works only for the phone, account and connection it was made for", async () => {
  const world = await additionWorld();
  const other = await world.connectAnotherApp();
  const started = await world.start("work-phone");
  assert.deepEqual(await world.finish(started, { phone: "000000000009" }), { error: "expired" });
  assert.deepEqual(await world.finish(started, { agent: other }), { error: "expired" });
  assert.deepEqual(await world.finish(started, { ticket: started.ticket.slice(0, -4) + "AAAA" }), { error: "expired" });
  assert.deepEqual(await world.finish(started, { ticket: "" }), { error: "expired" });
  world.me.accountId = SECOND_ACCOUNT;
  assert.deepEqual(await world.finish(started), { error: "agent_gone" });
  world.env.OWNER.get(SECOND_ACCOUNT).listAgentSets = () => [world.agentId];
  assert.deepEqual(await world.finish(started), { error: "expired" });
  world.me.accountId = OWNER;
  assert.deepEqual(world.frames, []);
  await assertUnchanged(world);
  assert.deepEqual(await world.listPhones(other), ["work-phone", "tablet"]);
  assert.deepEqual(await world.finish(started), { device: "old" });
});

test("a ticket works once", async () => {
  const world = await additionWorld();
  const started = await world.start();
  assert.deepEqual(await world.finish(started), { device: "old" });
  assert.deepEqual(await world.finish(started), { error: "already_added" });
  await world.set.removePhone(OWNER, NEW);
  assert.deepEqual(await world.finish(started), { error: "expired" });
  await assertUnchanged(world);
});

test("a ticket ends after its time, and when the phone starts again", async (t) => {
  const pass = moveClock(t);
  const world = await additionWorld();
  const first = await world.start("tablet");
  const second = await world.start("work-phone");
  assert.deepEqual(await world.finish(first), { error: "expired" });
  assert.equal(second.expiresAtMs, Date.now() + 300_000);
  pass(300_000);
  assert.deepEqual(await world.finish(second), { error: "expired" });
  await assertUnchanged(world);
});

test("an answer that isn't an approval of this request adds nothing and ends the ticket", async () => {
  const world = await additionWorld();
  const answers: ((started: Started) => string)[] = [
    (started) => buildPhoneLocation(started, { state: "another" }),
    (started) => buildPhoneLocation(started, { iss: "https://elsewhere.example" }),
    (started) => buildPhoneLocation(started, { code: "" }),
    (started) => buildPhoneLocation(started, { error: "access_denied" }),
    (started) => buildPhoneLocation(started).replace("client.example", "elsewhere.example"),
    () => "not an address",
  ];
  for (const answer of answers) {
    const started = await world.start("work-phone");
    assert.deepEqual(await world.finish(started, { location: answer(started) }), { error: "not_approved" });
    assert.deepEqual(await world.finish(started), { error: "expired" });
  }
  assert.deepEqual(world.frames, []);
  await assertUnchanged(world);
});

test("a phone that isn't connected keeps its ticket and finishes later", async () => {
  const world = await additionWorld();
  const started = await world.start("work-phone");
  world.state.offline = new Set([NEW]);
  assert.deepEqual(await world.finish(started), { error: "offline" });
  assert.deepEqual(world.frames, []);
  await assertUnchanged(world);
  world.state.offline = new Set();
  assert.deepEqual(await world.finish(started), { device: "old" });
});

test("the replaced phone stays when the new one doesn't give its access", async () => {
  const world = await additionWorld();
  world.state.tokenStatus = 400;
  const started = await world.start("work-phone");
  assert.deepEqual(await world.finish(started), { error: "not_approved" });
  world.state.tokenStatus = 200;
  assert.deepEqual(await world.finish(started), { error: "expired" });
  await assertUnchanged(world);
});

test("what changes between the start and the finish is checked again", async () => {
  const change = async (prepare: (world: AdditionWorld) => unknown, replaces?: string) => {
    const world = await additionWorld();
    const started = await world.start(replaces);
    await prepare(world);
    return { world, answer: await world.finish(started) };
  };
  const gone = await change(disconnect, "work-phone");
  assert.deepEqual(gone.answer, { error: "agent_gone" });
  const signedOut = await change(async (world) => { await signAppOut(world); world.state.tokenStatus = 200; });
  assert.deepEqual(signedOut.answer, { error: "signed_out" });
  assert.deepEqual((await change(({ set }) => set.removePhone(OWNER, OLD), "work-phone")).answer, { error: "unknown_device" });
  assert.deepEqual((await change(fillConnection)).answer, { error: "full" });
  const unlinked = await change(({ env }) => env.OWNER.get(OWNER).removePhone(NEW), "work-phone");
  assert.deepEqual(unlinked.answer, { error: "expired" });
  await assertUnchanged(unlinked.world);
  const renamed = await change(({ set }) => { set.rename(OWNER, OLD, "drawer"); set.rename(OWNER, OTHER, "work-phone"); }, "work-phone");
  assert.deepEqual(renamed.answer, { device: "old" });
  assert.deepEqual((await renamed.world.set.roster())!.members.map(({ phoneId }) => phoneId), [OTHER, NEW]);
});

for (const [name, interrupt, answer] of [
  ["the owner disconnects the app", disconnect, "agent_gone"],
  ["the phone leaves the account", ({ env }: AdditionWorld) => env.OWNER.get(OWNER).removePhone(NEW), "not_approved"],
  ["the phone to replace is removed", ({ set }: AdditionWorld) => set.removePhone(OWNER, OLD), "unknown_device"],
  ["the phone starts again", ({ start }: AdditionWorld) => start("work-phone"), "expired"],
] as const) {
  test("nothing is added when " + name + " while the phone gives its access", async () => {
    const world = await additionWorld();
    const started = await world.start("work-phone");
    world.interruptPhone(() => interrupt(world));
    assert.deepEqual(await world.finish(started), { error: answer });
    assert.ok(!(await world.listPhones()).includes("old"));
    assert.deepEqual(world.endings.filter(({ id }) => id === NEW), [{ id: NEW, ref: "agent" + NEW, kind: "sign_out" }]);
  });
}

test("of two finishes at once only one counts", async () => {
  const world = await additionWorld();
  const started = await world.start("work-phone");
  const answers = await Promise.all([world.finish(started), world.finish(started)]);
  assert.equal(answers.filter(({ device }) => device === "old").length, 1);
  assert.ok(["try_later", "already_added"].includes(answers.find(({ error }) => error !== undefined).error));
  assert.equal(world.frames.filter(({ frame }) => frame.path === "/token").length, 1);
  assert.deepEqual(await world.listPhones(), ["tablet", "old"]);
});

test("the dashboard and the phone can't add the same phone twice", async () => {
  const world = await additionWorld();
  const page = await world.get(ApiPath.AddAgentPhone, new URLSearchParams({ agent: world.agentId }));
  const picked = await world.press(page.headers.get("location")!, "choose", [NEW]);
  const started = await world.start();
  assert.deepEqual(await world.finish(started), { device: "old" });
  await world.check(picked.headers.get("location")!);
  assert.deepEqual(await world.listPhones(), ["work-phone", "tablet", "old"]);
});

test("access the relay couldn't save is ended on the phone, and access it did save is kept", async () => {
  for (const isSaved of [false, true]) {
    const world = await additionWorld();
    const started = await world.start("work-phone");
    const { finishPhoneAddition } = world.set;
    world.set.finishPhoneAddition = async (...asked: Parameters<typeof finishPhoneAddition>) => {
      if (isSaved) await finishPhoneAddition.apply(world.set, asked);
      throw new Error("stopped");
    };
    await assert.rejects(world.finish(started), /stopped/);
    assert.deepEqual(await world.listPhones(), isSaved ? ["tablet", "old"] : ["work-phone", "tablet"]);
    assert.deepEqual(world.endings.map(({ id, kind }) => [id, kind]), isSaved ? [[OLD, "revoke"]] : [[NEW, "sign_out"]]);
    assert.equal(readQuestions(world), undefined);
  }
});

test("signing the app out ends an open ticket, even if the app signs in again in time", async () => {
  const world = await additionWorld();
  const started = await world.start();
  await signAppOut(world);
  world.state.tokenStatus = 200;
  world.state.status = 200;
  assert.equal(readQuestions(world), undefined);
  await world.connectAnotherComputer([OLD]);
  assert.deepEqual(await world.finish(started), { error: "expired" });
});

test("a request nobody finished is deleted when its 5 minutes end", async (t) => {
  const pass = moveClock(t);
  const world = await additionWorld();
  await world.start();
  assert.equal(world.stores.get(world.agentId)!.alarms.at(-1), Date.now() + 300_000);
  pass(300_000);
  await world.set.alarm();
  assert.equal(readQuestions(world), undefined);
});

test("a request left open doesn't hide that the phone ended its connection", async () => {
  const world = await additionWorld();
  await world.start();
  await world.addOnDashboard(NEW);
  assert.equal(readQuestions(world), undefined);
  assert.equal(await world.set.dropMemberEndedOnPhone(OWNER, NEW, "agent" + NEW), true);
  assert.deepEqual(await world.listPhones(), ["work-phone", "tablet"]);
});

test("no phone joins a sign-in that is past its end but not cleared yet", async (t) => {
  const pass = moveClock(t);
  const world = await additionWorld();
  pass(GRANT_LIFETIME_MS);
  assert.equal((await world.requestStart()).reply.error, "signed_out");
});

test("asking too often is refused without using up what other sign-ins need", async () => {
  const world = await additionWorld();
  for (let n = 0; n < UNCOUNTED_PER_MINUTE[UncountedRequest.PhoneAddition]; n++) await world.finish({ ticket: "", authorizeQuery: "", expiresAtMs: 0 }, { location: "" });
  assert.deepEqual((await world.requestStart()).reply, { error: "try_later" });
  assert.equal(world.env.OWNER.get(OWNER).admitUncounted(UncountedRequest.SignIn, Date.now()), true);
  await world.addOnDashboard(NEW);
  assert.deepEqual(await world.listPhones(), ["work-phone", "tablet", "old"]);
});
