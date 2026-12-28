import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { GATEWAY } from "./support/hosts.ts";
import { RelayWorld } from "./support/relay-world.ts";

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

test("a page in the test browser reaches the test relay and no other host", async () => {
  const browser = await world.createOwner().openBrowser();
  try {
    const res = await browser.page.goto(`${GATEWAY}/link`);
    assert.equal(res?.status(), 200);
    for (const address of ["https://mcp.receptor.sh/", "https://example.com/", "http://192.0.2.1/"]) {
      await assert.rejects((await browser.openTab()).goto(address), /ERR_FAILED/, address);
    }
  } finally { await browser.close(); }
});
