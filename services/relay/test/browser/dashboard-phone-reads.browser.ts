import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { CLAUDE, DashboardOwner } from "./support/dashboard-owner.ts";
import { readTestClockMs } from "./support/clock.ts";
import { RelayWorld } from "./support/relay-world.ts";
import type { ScriptedPhone } from "./support/scripted-phone.ts";

const MINUTE_MS = 60_000;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

function fillActivity(phone: ScriptedPhone, count: number): void {
  const connection = phone.connections[0].ref;
  phone.activity = Array.from({ length: count }, (_, at) => ({
    seq: count - at, ts: readTestClockMs() - at * MINUTE_MS, action: "cmd", connection, detail: JSON.stringify({ done: `Read message ${count - at}`, line: "receptor sms list" }), outcome: "exit 0",
  }));
}

test("Activity is read from the phone, names the agent, loads older entries and opens one", async () => {
  const owned = await DashboardOwner.create(world, { clients: [CLAUDE] });
  const { phones: [phone] } = owned;
  fillActivity(phone, 70);
  try {
    const page = await owned.open(`/phones/${phone.id}/activity`);
    await page.getByText("50 entries loaded.").waitFor();
    await page.getByRole("cell", { name: "claude.agent.localhost", exact: true }).first().waitFor();
    await page.getByRole("button", { name: "Load more" }).click();
    await page.getByText("70 entries.").waitFor();
    await page.getByRole("searchbox", { name: "Find in Activity" }).fill("message 7");
    await page.getByText("2 of 70 loaded entries.").waitFor();
    await page.getByRole("button", { name: "Read message 70" }).click();
    const pane = page.getByRole("complementary", { name: "Read message 70" });
    await pane.getByText("receptor sms list").waitFor();
  } finally { await owned.close(); }
});

test("an entry the phone keeps private shows its action and says where the details are", async () => {
  const owned = await DashboardOwner.create(world, { clients: [] });
  const { phones: [phone] } = owned;
  phone.activity = [{ seq: 1, ts: readTestClockMs(), action: "sms.send" }];
  try {
    const page = await owned.open(`/phones/${phone.id}/activity`);
    await page.getByRole("cell", { name: "See details on the phone" }).waitFor();
  } finally { await owned.close(); }
});

const READS: [string, (phone: ScriptedPhone) => void, RegExp][] = [
  ["keeps its agents private", (phone) => { phone.healthStatus = 403; }, /Open Receptor on Pixel to see its agents\./],
  ["needs an update", (phone) => { phone.healthStatus = 404; }, /Update Receptor on Pixel to see its agents here\./],
];

for (const [state, prepare, text] of READS) {
  test(`a phone that ${state} still lists the agents the account knows`, async () => {
    const owned = await DashboardOwner.create(world);
    const { phones: [phone] } = owned;
    prepare(phone);
    try {
      const page = await owned.open(`/phones/${phone.id}`);
      await page.getByText(text).waitFor();
      await page.getByRole("row", { name: /claude\.agent\.localhost/ }).waitFor();
      assert.equal(await page.getByRole("button", { name: "Read again from Pixel" }).count(), 0);
      assert.equal(await page.getByRole("button", { name: "Disconnect claude.agent.localhost" }).count(), 1);
    } finally { await owned.close(); }
  });
}

test("a disconnected phone isn't asked for anything, and its history shows and clears", async () => {
  const owned = await DashboardOwner.create(world);
  const { phones: [phone] } = owned;
  await phone.goOffline();
  const asked = phone.requests.length;
  try {
    const page = await owned.open(`/phones/${phone.id}`);
    await page.getByText(/Pixel is disconnected\./).waitFor();
    await page.getByRole("link", { name: "Activity", exact: true }).click();
    await page.getByText("Activity can't be shown right now").waitFor();
    await page.getByRole("link", { name: "Connection history" }).click();
    await page.getByRole("button", { name: "Clear connection history" }).click();
    await page.getByText("Cleared the connection history.").waitFor();
    await page.getByText("No slow or failed requests in the last 7 days.").waitFor();
    assert.equal(phone.requests.length, asked);
    assert.equal(await page.getByRole("button", { name: "Pause Receptor" }).count(), 0);
  } finally { await owned.close(); }
});

test("back and forward move between pages, and each page has its own title and address", async () => {
  const owned = await DashboardOwner.create(world);
  const { phones: [phone] } = owned;
  try {
    const page = await owned.open("/");
    await page.getByRole("navigation", { name: "Dashboard" }).getByRole("link", { name: /^Agents/ }).click();
    await page.getByRole("heading", { level: 1, name: "Agents" }).waitFor();
    assert.match(await page.title(), /^Agents/);
    await page.getByRole("navigation", { name: "Dashboard" }).getByRole("link", { name: /Pixel/ }).click();
    await page.getByRole("heading", { level: 1, name: "Pixel" }).waitFor();
    assert.ok(page.url().endsWith(`/phones/${phone.id}`));
    await page.goBack();
    await page.getByRole("heading", { level: 1, name: "Agents" }).waitFor();
    await page.goForward();
    await page.getByRole("heading", { level: 1, name: "Pixel" }).waitFor();
    await page.reload();
    await page.getByRole("heading", { level: 1, name: "Pixel" }).waitFor();
  } finally { await owned.close(); }
});
