import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { CLAUDE, CODEX, confirm, CURSOR, DashboardOwner, readNotice } from "./support/dashboard-owner.ts";
import { RelayWorld } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";

const MINUTE_MS = 60_000;
const UNUSED_AFTER_MS = 25 * 60 * 60_000;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const DISCONNECTS: [string, (phone: ScriptedPhone) => void | Promise<void>, string[]][] = [
  ["is connected", () => undefined, []],
  ["is offline", (phone) => phone.goOffline(), ["Pixel will drop it when it's back online."]],
];

for (const [state, prepare, lines] of DISCONNECTS) {
  test(`an agent on a phone that ${state} is cut off, and the page says so apart from what the phone did`, async () => {
    const owned = await DashboardOwner.create(world);
    const { phones: [phone], agents: [{ id, agent, tokens }] } = owned;
    try {
      const page = await owned.open(`/agents/${id}`);
      await page.getByRole("button", { name: "Pause on Pixel" }).waitFor();
      await prepare(phone);
      await page.getByRole("button", { name: "Disconnect", exact: true }).click();
      await confirm(page, "Disconnect");
      assert.deepEqual(await readNotice(page), ["claude.agent.localhost can't use Pixel any more.", ...lines]);
      assert.equal((await agent.call(tokens, "pixel")).status, 401);
      assert.deepEqual((await owned.readOverview()).agents, []);
    } finally { await owned.close(); }
  });
}

test("the agents nobody has used are picked in one press, listed before they are disconnected, and the used one stays", async () => {
  const owned = await DashboardOwner.create(world, { clients: [CLAUDE, CODEX, CURSOR] });
  const { agents: [used], phones: [phone] } = owned;
  await used.agent.call(used.tokens, "pixel");
  await world.skipTime(UNUSED_AFTER_MS);
  try {
    const page = await owned.open("/agents");
    await page.getByRole("button", { name: "Select 2 unused" }).click();
    await page.getByRole("region", { name: "Selected agents" }).getByText("2 agents selected").waitFor();
    await page.getByRole("button", { name: "Disconnect…" }).click();
    const dialog = page.getByRole("dialog", { name: "Disconnect 2 agents?" });
    const listed = await dialog.getByRole("listitem").allInnerTexts();
    assert.equal(listed.length, 2);
    for (const name of ["codex.agent.localhost", "cursor.agent.localhost"]) assert.ok(listed.some((text) => text.includes(name) && /Never used/.test(text) && /Pixel/.test(text)), listed.join());
    await confirm(page, "Disconnect 2 agents");
    assert.deepEqual(await readNotice(page), ["2 agents can't use your phones any more."]);
    assert.deepEqual((await owned.readOverview()).agents.map(({ id }) => id), [used.id]);
    assert.equal(phone.connections.length, 1);
    await page.getByRole("region", { name: "Selected agents" }).waitFor({ state: "detached" });
  } finally { await owned.close(); }
});

test("an agent two accounts signed in to is one row, and each sign-in can be signed out on its own", async () => {
  const owned = await DashboardOwner.create(world, { phones: ["Pixel", "Tablet"] });
  const { owner, phones: [pixel, tablet], agents: [{ id, agent, tokens }] } = owned;
  await world.skipTime(MINUTE_MS);
  const other = owner.createAgent(CLAUDE);
  const otherTokens = await other.signIn(owner.cookie, [pixel.id]);
  await other.call(otherTokens, "pixel");
  try {
    const page = await owned.open("/agents");
    const row = page.getByRole("row").filter({ hasText: "claude.agent.localhost" });
    await row.first().waitFor();
    assert.equal(await row.count(), 1);
    assert.ok(!(await row.innerText()).includes(id.slice(0, 6)));
    await row.getByRole("link").click();
    const items = page.locator(".sign-in-item");
    await items.first().waitFor();
    const texts = (await items.allInnerTexts()).map((text) => text.replaceAll(/,[^,\n]*\d{4} at [^\n·]*/g, ""));
    assert.equal(texts.length, 2);
    assert.match(texts[0], /Signed in [\s\S]*Used just now[\s\S]* · Pixel\s+Sign out/);
    assert.match(texts[1], /Signed in [\s\S]*Never used · Pixel, Tablet\s+Sign out/);
    const [laterTime, earlierTime] = texts.map((text) => /Signed in (.* \d{2}:\d{2})/.exec(text)?.[1]);
    assert.ok(laterTime && earlierTime && laterTime !== earlierTime, `Two sign-ins on one day look alike: ${texts.join(" | ")}`);
    await items.nth(1).getByRole("button", { name: /^Sign out/ }).click();
    const dialog = page.getByRole("dialog", { name: "Sign out this claude.agent.localhost sign-in?" });
    await dialog.getByText(`The sign-in from ${earlierTime} won't be able to use Pixel or Tablet.`).waitFor();
    await dialog.getByText("No other sign-in uses Tablet, so claude.agent.localhost will be removed from it.").waitFor();
    assert.equal((await agent.listDevicesReply(tokens)).status, 200);
    await confirm(page, "Sign out");
    assert.deepEqual(await readNotice(page), ["Signed out one claude.agent.localhost sign-in."]);
    await items.first().waitFor({ state: "detached" });
    await page.getByRole("heading", { name: "Sign-in", exact: true }).waitFor();
    assert.equal((await agent.listDevicesReply(tokens)).status, 401);
    assert.match(await (await other.call(otherTokens, "pixel")).text(), /Hello from Pixel/);
    assert.deepEqual([pixel.connections.length, tablet.connections.length], [1, 0]);
  } finally { await owned.close(); }
});

test("one phone is removed from an agent, and a phone's name for it is changed or refused", async () => {
  const owned = await DashboardOwner.create(world, { phones: ["Pixel", "Tablet"] });
  const { agents: [{ id, agent, tokens }] } = owned;
  try {
    const page = await owned.open(`/agents/${id}`);
    await page.getByRole("button", { name: "Rename pixel" }).click();
    const name = page.getByRole("textbox", { name: "Name the agent uses" });
    await name.fill("tablet");
    await confirm(page, "Save");
    await page.getByText("Another of this agent's phones has this name. Choose a different one.").waitFor();
    assert.equal(await name.getAttribute("aria-invalid"), "true");
    await name.fill("work");
    await confirm(page, "Save");
    assert.deepEqual(await readNotice(page), ["claude.agent.localhost now calls Pixel work."]);
    assert.match(await (await agent.call(tokens, "work")).text(), /Hello from Pixel/);

    await page.getByRole("button", { name: "Remove Tablet" }).click();
    await page.getByRole("dialog").getByText("It can still use Pixel.").waitFor();
    await confirm(page, "Remove phone");
    await page.getByText("claude.agent.localhost can't use Tablet any more.").waitFor();
    assert.match(await (await agent.call(tokens, "work")).text(), /Hello from Pixel/);
  } finally { await owned.close(); }
});

test("an agent is paused on its phone, and the page says how to resume it", async () => {
  const owned = await DashboardOwner.create(world);
  const { agents: [{ id }], phones: [phone] } = owned;
  try {
    const page = await owned.open(`/agents/${id}`);
    await page.getByRole("button", { name: "Pause on Pixel" }).click();
    await confirm(page, "Pause agent");
    assert.deepEqual(await readNotice(page), ["Paused claude.agent.localhost on Pixel.", "Resume it in Receptor on Pixel."]);
    assert.equal(phone.connections[0].isPaused, true);
    await page.getByText("Resume it on the phone").waitFor();
    assert.equal(await page.getByRole("button", { name: "Pause on Pixel" }).count(), 0);
  } finally { await owned.close(); }
});

test("an agent only the phone knows is listed, and is said to be disconnected only when the phone did it", async () => {
  const owned = await DashboardOwner.create(world);
  const { phones: [phone] } = owned;
  phone.connections.push({ ...phone.connections[0], ref: randomBytes(16).toString("hex"), name: "Laptop" });
  try {
    const page = await owned.open(`/phones/${phone.id}`);
    const row = page.getByRole("row", { name: /^Laptop/ });
    await row.getByText("Only on this phone").waitFor();
    phone.narrowing = "refused";
    await page.getByRole("button", { name: "Disconnect Laptop" }).click();
    await confirm(page, "Disconnect");
    assert.deepEqual(await readNotice(page), ["Laptop is still connected to Pixel.", "Disconnect it in Receptor on Pixel."]);
    phone.narrowing = "applied";
    await page.getByRole("button", { name: "Disconnect Laptop" }).click();
    await confirm(page, "Disconnect");
    await page.getByText("Laptop can't use Pixel any more.").waitFor();
    await row.waitFor({ state: "detached" });
    assert.equal(phone.connections.length, 1);
  } finally { await owned.close(); }
});
