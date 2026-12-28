import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import assert from "node:assert/strict";
import { AGENT_CALLBACK, GATEWAY } from "../browser/support/hosts.ts";
import { RelayWorld, TestOwner } from "../browser/support/relay-world.ts";
import type { AgentTokens, ScriptedAgent } from "../browser/support/scripted-agent.ts";
import { PhoneServer } from "./phone-server.ts";

const CLIENT = "https://claude.agent.localhost/client";
const isBackInApp = (url: URL) => url.href.startsWith(AGENT_CALLBACK) && url.searchParams.has("code");

async function run(agent: ScriptedAgent, tokens: AgentTokens, cmd: string): Promise<string> {
  const res = await agent.call(tokens, "pixel", cmd);
  return `${res.status} ${await res.text()}`;
}

test("an owner signs in, approves on the real phone server, uses, pauses and disconnects an agent, and connects it again", { timeout: 180_000 }, async () => {
  const stateFolder = await mkdtemp(join(tmpdir(), "relay-e2e-"));
  let world = await RelayWorld.open({ stateFolder });
  const { identity } = world.createOwner();
  const owner = () => new TestOwner(world, identity);
  const { id, secret } = await world.enrol(owner().cookie);
  const phone = PhoneServer.start(world, { id, secret, name: "Pixel", clientId: CLIENT, redirect: AGENT_CALLBACK });
  try {
    await phone.next("online");
    assert.equal((await phone.next("owner")).linked, true);
    phone.send("hold");

    const agent = owner().createAgent(CLIENT);
    const browser = await owner().openBrowser({ isSignedIn: false });
    const { page } = browser;
    await page.goto(GATEWAY + agent.buildAuthorizePath());
    await page.getByRole("button", { name: "Sign in with the test account" }).click();
    await page.getByRole("heading", { name: "Choose phones" }).waitFor();
    await page.getByRole("button", { name: "Continue" }).click();
    await page.getByRole("heading", { name: "Approve on Pixel" }).waitFor();
    const { matchNumber } = await phone.next("request");
    await page.getByText(matchNumber!, { exact: true }).waitFor();
    phone.send("approve");
    await page.waitForURL(isBackInApp);
    const tokens = await agent.redeem(new URL(page.url()).searchParams.get("code")!);
    assert.match(await run(agent, tokens, "echo from-the-phone"), /^200 .*from-the-phone/s);
    const [ref] = await phone.listRefs();

    await page.goto(`${GATEWAY}/agents`);
    await page.getByRole("link", { name: /claude/i }).first().waitFor();

    const { port, bindings } = world;
    await browser.close();
    await world.close();
    await phone.next("offline");
    world = await RelayWorld.open({ stateFolder, port, vars: { DEVICE_SET_KEY: bindings.DEVICE_SET_KEY, RELAY_NARROW_KEY: bindings.RELAY_NARROW_KEY } });
    await phone.next("online");
    const again = owner().createAgent(CLIENT);
    assert.match(await run(again, tokens, "echo after-the-deploy"), /^200 .*after-the-deploy/s);

    const paused = await (await owner().post("/api/pause", { phoneId: id, ref })).json();
    assert.deepEqual(paused, { phone: { phoneId: id, result: "done" } });
    assert.equal((await phone.next("narrowed")).kind, "pause_agent");
    assert.match(await run(again, tokens, "echo paused"), /paused/i);

    const overview = await (await owner().get("/api/overview")).json() as { agents: { id: string }[] };
    const agentId = overview.agents[0].id;
    const disconnected = await (await owner().post("/api/agents/disconnect", { agentIds: [agentId] })).json();
    assert.deepEqual(disconnected, { agents: [{ agentId, isFound: true, isCutOff: true, phones: [{ phoneId: id, result: "done" }] }] });
    assert.equal((await phone.next("narrowed")).ref, ref);
    assert.match(await run(again, tokens, "echo cut-off"), /^401 /);
    assert.deepEqual(await phone.listRefs(), []);

    const reconnected = await again.signIn(owner().cookie, [id]);
    assert.match(await run(again, reconnected, "echo back-again"), /^200 .*back-again/s);
    assert.equal((await phone.listRefs()).length, 1);
  } finally {
    await phone.stop();
    await world.close();
    await rm(stateFolder, { recursive: true, force: true });
  }
});

test("two accounts of one app share the real phone's one connection, and signing one out leaves the other working", { timeout: 180_000 }, async () => {
  const world = await RelayWorld.open();
  const owner = world.createOwner();
  const { id, secret } = await world.enrol(owner.cookie);
  const phone = PhoneServer.start(world, { id, secret, name: "Pixel", clientId: CLIENT, redirect: AGENT_CALLBACK });
  try {
    await phone.next("online");
    const agent = owner.createAgent(CLIENT);
    const first = await agent.signIn(owner.cookie, [id]);
    assert.match(await run(agent, first, "echo first-alone"), /^200 .*first-alone/s);
    const [refBefore] = await phone.listRefs();

    const second = await agent.signIn(owner.cookie, [id]);
    assert.match(await run(agent, first, "echo first-again"), /^200 .*first-again/s);
    assert.match(await run(agent, second, "echo second-here"), /^200 .*second-here/s);
    const refs = await phone.listRefs();
    assert.equal(refs.length, 1);
    assert.notEqual(refs[0], refBefore);

    const { agents: [entry, ...others] } = await (await owner.get("/api/overview")).json() as { agents: { id: string; signIns: { id: string }[] }[] };
    assert.deepEqual(others, []);
    assert.equal(entry.signIns.length, 2);
    assert.equal((await owner.post("/api/agents/sign-out", { agentId: entry.id, signInId: entry.signIns[0].id })).status, 200);
    const answers = [await run(agent, first, "echo still-here"), await run(agent, second, "echo still-here")];
    assert.deepEqual(answers.map((answer) => answer.slice(0, 3)).sort(), ["200", "401"]);
    assert.deepEqual(await phone.listRefs(), refs);
  } finally {
    await phone.stop();
    await world.close();
  }
});
