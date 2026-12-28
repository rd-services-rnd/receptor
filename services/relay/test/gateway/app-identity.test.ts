import { test } from "node:test";
import assert from "node:assert/strict";
import { findAppIdentity } from "../../src/gateway/app-identity.ts";
import { buildClientDocument, parseRegistration } from "../../src/gateway/client-document.ts";

const documents = { origin: "https://mcp.gateway.test", routeKey: "route-key" };

async function register(...redirects: string[]): Promise<string> {
  return (await buildClientDocument({ n: "Claude", r: redirects }, documents.origin, documents.routeKey)).client_id;
}

test("a sign-in names the host its code goes to, not the first host the app registered", async () => {
  const clientId = await register("https://claude.ai/callback", "https://attacker.example/cb");
  assert.deepEqual(await findAppIdentity(clientId, "https://attacker.example/cb", documents), { name: "Claude", host: "attacker.example" });
  assert.deepEqual(await findAppIdentity(clientId, "https://claude.ai/callback", documents), { name: "Claude", host: "claude.ai" });
});

test("a name loses the characters that draw nothing or reorder the text after it", async () => {
  const nameOf = async (n: string) => (await findAppIdentity((await buildClientDocument({ n, r: ["https://app.example/cb"] }, documents.origin, documents.routeKey)).client_id, null, documents)).name;
  assert.equal(await nameOf("Cla\u202Eude\u200B\u034F"), "Claude");
  assert.equal(await nameOf("\u202E\u200B"), null);
  const registered = parseRegistration(JSON.stringify({ client_name: "Cla\u202Eude", redirect_uris: ["https://app.example/cb"] }));
  assert.equal(registered.kind === "client" && registered.client.n, "Claude");
});

test("with no sign-in to go by, an app has a host only when every address it registered shares it", async () => {
  assert.deepEqual(await findAppIdentity(await register("https://claude.ai/a", "https://claude.ai/b"), null, documents), { name: "Claude", host: "claude.ai" });
  assert.deepEqual(await findAppIdentity(await register("https://claude.ai/a", "https://attacker.example/cb"), null, documents), { name: "Claude", host: null });
});

test("an app the relay didn't register is named by its own address, and one it can't read by nothing", async () => {
  assert.deepEqual(await findAppIdentity("https://claude.ai/client.json", "https://claude.ai/callback", documents), { name: null, host: "claude.ai" });
  assert.deepEqual(await findAppIdentity(`${documents.origin}/clients/forged.${"0".repeat(64)}`, "https://attacker.example/cb", documents), { name: null, host: null });
  assert.deepEqual(await findAppIdentity(null, null, documents), { name: null, host: null });
});
