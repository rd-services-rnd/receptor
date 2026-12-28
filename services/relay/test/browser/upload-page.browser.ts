import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import { GATEWAY } from "./support/hosts.ts";
import { RelayWorld } from "./support/relay-world.ts";

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

test("a visitor sends a file from the relay's own upload page, and no script the phone sends runs", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  phone.uploadPage = "<!doctype html><title>Phone page</title><script>document.title = 'ran'</script>";
  const browser = await owner.openBrowser();
  try {
    await browser.page.goto(`${GATEWAY}/u/${phone.routePrefix}upload-token`);
    await browser.page.getByRole("heading", { name: "Send a file to the phone" }).waitFor();
    await browser.page.getByLabel("File").setInputFiles({ name: "note.txt", mimeType: "text/plain", buffer: Buffer.from("hello") });
    await browser.page.getByRole("button", { name: "Send" }).click();
    await browser.page.getByRole("heading", { name: "Sent" }).waitFor();
    assert.equal(await browser.page.title(), "Sent · Receptor");
    assert.deepEqual(browser.posts.map(({ origin, status }) => [origin, status]), [[GATEWAY, 200]]);
    assert.deepEqual(phone.requests.filter(({ path }) => path.startsWith("/u/")).map(({ method }) => method), ["GET", "GET", "POST"]);
  } finally { await browser.close(); }
});
