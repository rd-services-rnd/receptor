import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { CLAUDE, CODEX, confirm, DashboardOwner, readNotice } from "./support/dashboard-owner.ts";
import { CONTROL } from "./support/hosts.ts";
import { RelayWorld } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const DIRECT_LINE = "Agents connected another way, such as over Tailscale, may still have access.";
const PHONE_STATES: [string, (phone: ScriptedPhone) => void | Promise<void>, string[]][] = [
  ["is connected", () => undefined, ["No agent can use Pixel any more."]],
  ["is offline", (phone) => phone.goOffline(), [
    "Agents that use your Receptor address can't use Pixel any more.", "Pixel will drop them when it's back online.", `${DIRECT_LINE} Choose Disconnect every agent again when Pixel is connected.`,
  ]],
  ["refuses", (phone) => { phone.narrowing = "refused"; }, [
    "Agents that use your Receptor address can't use Pixel any more.", "Pixel still lists them. Disconnect them in Receptor on the phone.", `${DIRECT_LINE} Disconnect them in Receptor on Pixel.`,
  ]],
];

for (const [state, prepare, notice] of PHONE_STATES) {
  test(`disconnecting every agent of a phone that ${state} says what is certain and what isn't`, async () => {
    const owned = await DashboardOwner.create(world, { clients: [CLAUDE, CODEX] });
    const { phones: [phone], agents } = owned;
    try {
      const page = await owned.open(`/phones/${phone.id}`);
      await page.getByRole("button", { name: "Pause claude.agent.localhost" }).waitFor();
      await prepare(phone);
      await page.getByRole("button", { name: "Disconnect every agent" }).click();
      assert.deepEqual((await page.getByRole("dialog").getByRole("listitem").allInnerTexts()).sort(), ["claude.agent.localhost", "codex.agent.localhost"]);
      await confirm(page, "Disconnect every agent");
      assert.deepEqual(await readNotice(page), notice);
      for (const { agent, tokens } of agents) assert.equal((await agent.call(tokens, "pixel")).status, 401);
    } finally { await owned.close(); }
  });
}

const PAUSES: [string, (phone: ScriptedPhone) => void, string[]][] = [
  ["confirms", () => undefined, ["Paused Receptor on Pixel.", "Resume it in Receptor on Pixel."]],
  ["refuses", (phone) => { phone.narrowing = "refused"; }, ["Pixel didn't pause Receptor.", "Pause it in Receptor on Pixel."]],
];

for (const [state, prepare, notice] of PAUSES) {
  test(`pausing a phone that ${state} says what the phone did`, async () => {
    const owned = await DashboardOwner.create(world, { clients: [] });
    const { phones: [phone] } = owned;
    prepare(phone);
    try {
      const page = await owned.open(`/phones/${phone.id}`);
      await page.getByRole("button", { name: "Pause Receptor" }).click();
      await confirm(page, "Pause Receptor");
      assert.deepEqual(await readNotice(page), notice);
      assert.deepEqual(phone.listNarrowKinds(), ["pause"]);
    } finally { await owned.close(); }
  });
}

test("every connected phone is paused in one press, and a disconnected one is said not to be", async () => {
  const owned = await DashboardOwner.create(world, { phones: ["Pixel", "Tablet"], clients: [] });
  const { phones: [pixel, tablet] } = owned;
  await tablet.goOffline();
  try {
    const page = await owned.open("/");
    await page.getByRole("button", { name: "Pause every phone" }).click();
    await page.getByRole("dialog").getByText("Tablet is disconnected and can't be paused from here.").waitFor();
    await confirm(page, "Pause 1 phone");
    assert.deepEqual(await readNotice(page), ["Paused Receptor on Pixel.", "Resume Receptor on the phone to use it again."]);
    assert.deepEqual([pixel.listNarrowKinds(), tablet.listNarrowKinds()], [["pause"], []]);
  } finally { await owned.close(); }
});

test("a phone is renamed, hidden from new agents, then removed from the account", async () => {
  const owned = await DashboardOwner.create(world, { clients: [] });
  const { phones: [phone] } = owned;
  try {
    const page = await owned.open(`/phones/${phone.id}`);
    await page.getByRole("button", { name: "Edit phone" }).click();
    await page.getByRole("textbox", { name: "Name" }).fill(" ");
    await confirm(page, "Save");
    await page.getByText("Use 1 to 64 characters.").waitFor();
    await page.getByRole("textbox", { name: "Name" }).fill("Work phone");
    await page.getByRole("checkbox", { name: /Offer this phone/ }).uncheck();
    await confirm(page, "Save");
    await page.getByRole("heading", { level: 1, name: "Work phone" }).waitFor();
    await page.getByText("Not offered to new agents").waitFor();
    const [{ name, isOfferedToAgents }] = (await owned.readOverview()).phones;
    assert.deepEqual([name, isOfferedToAgents], ["Work phone", false]);

    await page.getByRole("button", { name: "Edit phone" }).click();
    await page.getByRole("button", { name: "Remove phone…" }).click();
    await confirm(page, "Remove phone");
    await page.getByText("Removed Work phone from your account.").waitFor();
    await page.getByText("Link your first phone").waitFor();
    assert.deepEqual((await owned.readOverview()).phones, []);
  } finally { await owned.close(); }
});

test("a code from another account's phone links it here, and a used code says to get a new one", async () => {
  const other = await DashboardOwner.create(world, { clients: [] });
  const owned = await DashboardOwner.create(world, { phones: [], clients: [] });
  const { phones: [phone] } = other;
  const res = await world.fetch(`${CONTROL}/v1/phone/link-code`, { method: "POST", headers: { Authorization: phone.authorization } });
  const { code } = await res.json() as { code: string };
  try {
    const page = await owned.open("/link-phone");
    const field = page.getByRole("textbox", { name: "Link code" });
    await field.fill("K7P2");
    await page.getByRole("button", { name: "Link phone" }).click();
    await page.getByText("A link code has 12 letters and numbers.").waitFor();
    await field.fill(code.toLowerCase());
    await page.getByRole("button", { name: "Link phone" }).click();
    await page.getByRole("heading", { level: 1, name: "Pixel" }).waitFor();
    assert.equal((await readNotice(page))[0], "Phone linked.");
    assert.deepEqual((await owned.readOverview()).phones.map(({ id }) => id), [phone.id]);

    await page.getByRole("link", { name: "Link a phone" }).click();
    await field.fill(code);
    await page.getByRole("button", { name: "Link phone" }).click();
    await page.getByText("This code is wrong, has expired or was already used. Get a new one in Receptor on the phone.").waitFor();
  } finally { await owned.close(); }
});
