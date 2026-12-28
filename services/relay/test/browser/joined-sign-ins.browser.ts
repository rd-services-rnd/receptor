import type { SetSummary } from "../../src/sets/set-lifecycle.ts";
import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { buildRoutedValue } from "../../src/gateway/gateway-route.ts";
import { TRANSFER_HEADER, TRANSFER_PATH } from "../../src/sets/set-transfer.ts";
import { CLAUDE, GATEWAY } from "./support/hosts.ts";
import { ROUTE_KEY } from "./support/relay-process.ts";
import { RelayWorld, type TestOwner } from "./support/relay-world.ts";
import type { AgentTokens, ScriptedAgent } from "./support/scripted-agent.ts";
import { PhoneTokenStore, TokensEnd } from "./support/phone-token-store.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";
import { waitFor } from "./support/wait-for.ts";

const MINUTE_MS = 60_000;
const DAY_MS = 86_400_000;
const SIGN_INS_MAX = 10;

class SignedInAccount {
  constructor(readonly agent: ScriptedAgent, public tokens: AgentTokens) {}

  async read(device: string): Promise<string> {
    return (await this.agent.call(this.tokens, device)).text();
  }

  async assertUses(...names: string[]): Promise<void> {
    for (const name of names) assert.match(await this.read(name.toLowerCase()), new RegExp(`Hello from ${name}`));
    assert.deepEqual((await this.agent.listDevices(this.tokens)).sort(), names.map((name) => name.toLowerCase()).sort());
  }

  async renew(): Promise<void> {
    const res = await this.agent.refresh(this.tokens);
    assert.equal(res.status, 200, await res.clone().text());
    this.tokens = await res.json() as AgentTokens;
  }

  async assertEnded(): Promise<void> {
    assert.equal((await this.agent.listDevicesReply(this.tokens)).status, 401);
    assert.equal((await this.agent.refresh(this.tokens)).status, 400);
  }
}

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const listSets = (owner: TestOwner) => world.callObject<string[]>("OWNER", owner.identity.subject, "listAgentSets");
const findSummary = async (owner: TestOwner) => (await world.callObject<SetSummary | null>("AGENT_SET", (await listSets(owner))[0], "findSummary", owner.identity.subject))!;
const runAlarm = async (owner: TestOwner) => world.callObject("AGENT_SET", (await listSets(owner))[0], "testAlarm");
const countPhones = async (owner: TestOwner) => (await findSummary(owner)).members.length;

async function askForTransfer(account: SignedInAccount, source: ScriptedPhone, targetDevice: string): Promise<number> {
  await account.read(source.name.toLowerCase());
  const permit = source.requests.findLast(({ path }) => path === "/mcp")!.headers[TRANSFER_HEADER];
  const url = `${GATEWAY}/f/${await buildRoutedValue(source.id, "hidden", ROUTE_KEY)}/notes`;
  const res = await world.fetch(GATEWAY + TRANSFER_PATH, { method: "POST", headers: { [TRANSFER_HEADER]: permit }, body: new URLSearchParams({ device: targetDevice, url }).toString() });
  return res.status;
}

async function openAccount(end: TokensEnd, names: string[]) {
  const owner = world.createOwner();
  const phones: ScriptedPhone[] = [];
  for (const name of names) phones.push(await owner.addPhone(name, { tokens: new PhoneTokenStore(end) }));
  const signIn = async (...chosen: ScriptedPhone[]) => {
    const agent = owner.createAgent(CLAUDE);
    return new SignedInAccount(agent, await agent.signIn(owner.cookie, chosen.map(({ id }) => id)));
  };
  return { owner, phones, signIn };
}

for (const end of Object.values(TokensEnd)) {
  test(`two accounts of one app keep working through calls, renewals and a phone reconnect, when a phone ends its tokens ${end}`, async () => {
    const { owner, phones: [pixel], signIn } = await openAccount(end, ["Pixel"]);
    const first = await signIn(pixel);
    await first.assertUses("Pixel");
    const second = await signIn(pixel);
    await first.assertUses("Pixel");
    await second.assertUses("Pixel");
    assert.equal((await listSets(owner)).length, 1);
    assert.equal(pixel.connections.length, 1);

    for (const account of [first, second, first]) {
      await account.renew();
      await world.skipTime(16 * MINUTE_MS);
      await account.renew();
      await account.assertUses("Pixel");
      await first.renew();
      await second.renew();
      await first.assertUses("Pixel");
      await second.assertUses("Pixel");
    }

    await pixel.goOffline();
    await pixel.goOnline();
    await first.assertUses("Pixel");
    await second.assertUses("Pixel");
    assert.deepEqual(pixel.listNarrowKinds(), []);
  });

  test(`each account reaches only the phones approved for it, when a phone ends its tokens ${end}`, async () => {
    const { owner, phones: [pixel, tablet, studio], signIn } = await openAccount(end, ["Pixel", "Tablet", "Studio"]);
    const first = await signIn(pixel, tablet);
    const second = await signIn(tablet, studio);
    assert.equal(await countPhones(owner), 3);
    for (let round = 0; round < 2; round++) {
      await first.assertUses("Pixel", "Tablet");
      await second.assertUses("Tablet", "Studio");
      assert.doesNotMatch(await first.read("studio"), /Hello/);
      assert.doesNotMatch(await second.read("pixel"), /Hello/);
      assert.doesNotMatch(await (await first.agent.call(first.tokens, "pixel", "receptor devices")).text(), /Studio/i);
      await world.skipTime(16 * MINUTE_MS);
      await first.renew();
      await second.renew();
    }
  });

  test(`a sign-in left after the phones approved it breaks no other account, when a phone ends its tokens ${end}`, async () => {
    const { owner, phones: [pixel, tablet], signIn } = await openAccount(end, ["Pixel", "Tablet"]);
    const first = await signIn(pixel);
    const leaving = owner.createAgent(CLAUDE);
    const code = await leaving.authorise(owner.cookie, [pixel.id, tablet.id]);
    await first.assertUses("Pixel");
    assert.equal(await countPhones(owner), 1);
    await world.skipTime(16 * MINUTE_MS);
    await runAlarm(owner);
    await assert.rejects(leaving.redeem(code));
    await first.renew();
    await first.assertUses("Pixel");
    await waitFor(() => tablet.connections.length === 0, "the phone only the unfinished sign-in used signs it out");
    assert.equal(pixel.connections.length, 1);
  });

  test(`a sign-in page closed before the owner approves breaks no other account, when a phone ends its tokens ${end}`, async () => {
    const { owner, phones: [pixel], signIn } = await openAccount(end, ["Pixel"]);
    const first = await signIn(pixel);
    pixel.approval = "wait";
    await owner.createAgent(CLAUDE).startAuthorising(owner.cookie, [pixel.id]);
    await first.assertUses("Pixel");
    pixel.approveWaiting();
    if (end === TokensEnd.AtApproval) assert.doesNotMatch(await first.read("pixel"), /Hello/);
    assert.equal((await findSummary(owner)).members[0].isSignedOut, false);
    await world.skipTime(MINUTE_MS);
    await runAlarm(owner);
    await first.assertUses("Pixel");
    await world.skipTime(16 * MINUTE_MS);
    await runAlarm(owner);
    await first.renew();
    await first.assertUses("Pixel");
    assert.deepEqual(pixel.listNarrowKinds(), []);
  });
}

test("a renewal in one account while the other calls, and two renewals at once, leave both working", async () => {
  const { phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const first = await signIn(pixel, tablet);
  const second = await signIn(pixel, tablet);
  for (let round = 0; round < 3; round++) {
    await world.skipTime(15 * MINUTE_MS - 20_000);
    await Promise.all([first.renew(), second.read("pixel"), second.read("tablet")]);
    await Promise.all([second.renew(), first.read("pixel"), first.read("tablet")]);
    await Promise.all([first.renew(), second.renew()]);
    await first.assertUses("Pixel", "Tablet");
    await second.assertUses("Pixel", "Tablet");
  }
});

for (const end of Object.values(TokensEnd)) {
  test(`an approval that lands during a phone's renewal leaves both accounts working, when a phone ends its tokens ${end}`, async () => {
    const { phones: [pixel], signIn } = await openAccount(end, ["Pixel"]);
    const first = await signIn(pixel);
    for (let round = 0; round < 3; round++) {
      await world.skipTime(15 * MINUTE_MS - 20_000);
      await first.renew();
      const [, second] = await Promise.all([Promise.all([first.read("pixel"), first.read("pixel")]), signIn(pixel)]);
      await first.assertUses("Pixel");
      await second.assertUses("Pixel");
    }
    assert.deepEqual(pixel.listNarrowKinds(), []);
  });
}

test("a renewal token used twice ends only its own sign-in, and its own phones are told", async () => {
  const { owner, phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const first = await signIn(pixel);
  const second = await signIn(pixel, tablet);
  const used = { ...second.tokens };
  await second.renew();
  await world.skipTime(2 * MINUTE_MS);
  assert.equal((await second.agent.refresh(used)).status, 400);
  await second.assertEnded();
  await first.assertUses("Pixel");
  await first.renew();
  assert.equal(await countPhones(owner), 1);
  await waitFor(() => tablet.connections.length === 0, "the phone no sign-in can use is told");
  assert.equal(pixel.connections.length, 1);
});

test("signing out the first account leaves the second working, and deletes the first one's keys", async () => {
  const { owner, phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const first = await signIn(pixel, tablet);
  const second = await signIn(tablet);
  const [agentId] = await listSets(owner);
  const [{ id: signInId }] = (await findSummary(owner)).signIns;
  const res = await owner.post("/api/agents/sign-out", { agentId, signInId });
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { isCutOff: true, phones: [{ phoneId: pixel.id, result: "done" }] });
  await first.assertEnded();
  await second.assertUses("Tablet");
  await second.renew();
  assert.equal(pixel.connections.length, 0);
  assert.equal(tablet.connections.length, 1);
  assert.ok(!JSON.stringify(await world.callObject("AGENT_SET", agentId, "testRead")).includes(signInId));
  const again = await owner.post("/api/agents/sign-out", { agentId, signInId });
  assert.deepEqual([again.status, await again.json()], [404, { error: "unknown_sign_in" }]);
});

test("a sign-in unused for 30 days ends by itself while the one in use goes on", async () => {
  const { owner, phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const idle = await signIn(pixel, tablet);
  const used = await signIn(pixel);
  for (let day = 0; day < 31; day += 10) {
    await used.renew();
    await world.skipTime(10 * DAY_MS);
  }
  await runAlarm(owner);
  await idle.assertEnded();
  await used.renew();
  await used.assertUses("Pixel");
  assert.equal((await findSummary(owner)).signIns.length, 1);
  await waitFor(() => tablet.connections.length === 0, "the idle sign-in's own phone signs it out");
});

test("an eleventh sign-in ends the one used least recently", async () => {
  const { owner, phones: [pixel], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel"]);
  const accounts: SignedInAccount[] = [];
  for (let n = 0; n < SIGN_INS_MAX; n++) {
    accounts.push(await signIn(pixel));
    await world.skipTime(MINUTE_MS / 10);
  }
  await accounts[0].assertUses("Pixel");
  await accounts[0].renew();
  await world.skipTime(MINUTE_MS / 10);
  accounts.push(await signIn(pixel));
  assert.equal((await findSummary(owner)).signIns.length, SIGN_INS_MAX);
  const [oldest, leastUsed, ...others] = accounts;
  await leastUsed.assertEnded();
  for (const account of [oldest, ...others]) await account.assertUses("Pixel");
});

test("a phone added to the entry works for every account signed in", async () => {
  const { owner, phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const first = await signIn(pixel);
  const second = await signIn(pixel);
  const [agentId] = await listSets(owner);
  await first.agent.addPhone(owner.cookie, agentId, tablet.id);
  await first.assertUses("Pixel", "Tablet");
  await second.assertUses("Pixel", "Tablet");
  await world.skipTime(16 * MINUTE_MS);
  await first.renew();
  await second.renew();
  await second.assertUses("Pixel", "Tablet");
  await first.assertUses("Pixel", "Tablet");
});

test("disconnecting the entry ends every account and tells every phone", async () => {
  const { owner, phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const first = await signIn(pixel);
  const second = await signIn(tablet);
  await owner.post("/api/agents/disconnect", { agentIds: await listSets(owner) });
  await first.assertEnded();
  await second.assertEnded();
  assert.deepEqual(await listSets(owner), []);
  await waitFor(() => pixel.connections.length + tablet.connections.length === 0, "both phones drop the agent");
});

test("a file link asked for by one account can't be aimed at another account's phone", async () => {
  const { phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const first = await signIn(pixel);
  const second = await signIn(pixel, tablet);
  await second.assertUses("Pixel", "Tablet");
  assert.equal(await askForTransfer(first, pixel, "tablet"), 404);
  assert.equal(await askForTransfer(second, pixel, "tablet"), 200);
});

test("signing in again after every phone signed out leaves one sign-in, and drops the phone it wasn't approved on", async () => {
  const { owner, phones: [pixel, tablet], signIn } = await openAccount(TokensEnd.AtExchange, ["Pixel", "Tablet"]);
  const first = await signIn(pixel, tablet);
  await world.skipTime(31 * DAY_MS);
  await runAlarm(owner);
  const again = await signIn(pixel);
  await again.assertUses("Pixel");
  await first.assertEnded();
  const { signIns, members, phase } = await findSummary(owner);
  assert.deepEqual([signIns.length, members.map(({ phoneId }) => phoneId), phase], [1, [pixel.id], "signed_in"]);
});
