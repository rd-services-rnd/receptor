import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { CONTROL, GATEWAY } from "./support/hosts.ts";
import { RelayWorld } from "./support/relay-world.ts";

const LONGER_THAN_A_CLERK_TOKEN_MS = 2 * 60_000;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

test("a phone links after a slow walk to fetch its code", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Work phone");
  const { code } = await (await world.fetch(`${CONTROL}/v1/phone/link-code`, { method: "POST", headers: { Authorization: phone.authorization } })).json() as { code: string };
  const next = world.createOwner();
  const browser = await next.openBrowser();
  try {
    await browser.page.goto(`${GATEWAY}/link`);
    await world.skipTime(LONGER_THAN_A_CLERK_TOKEN_MS);
    await browser.page.fill("input[name=code]", code);
    await browser.page.click("button[type=submit]");
    await browser.page.getByRole("heading", { name: "Phone linked" }).waitFor();
    assert.deepEqual(browser.posts.map(({ status }) => status), [200]);
  } finally { await browser.close(); }
});
