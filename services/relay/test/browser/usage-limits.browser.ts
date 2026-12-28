import { after, before, test } from "node:test";
import assert from "node:assert/strict";
import type { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { CLAUDE, GATEWAY } from "./support/hosts.ts";
import { readTestClockMs } from "./support/clock.ts";
import { connectMcpClient } from "./support/mcp-client.ts";
import { RelayWorld, type TestOwner } from "./support/relay-world.ts";
import type { AgentTokens } from "./support/scripted-agent.ts";

const DAILY_LIMIT_TEXT = /^Daily limit reached\. Try again in [a-z0-9 ]+\. More at \S+$/;
const DATA_LIMIT_TEXT = /^Monthly data limit reached\. Try again in [a-z0-9 ]+\. More at \S+$/;
const HANDSHAKES_PER_MINUTE = 600;
const MINUTE_MS = 60_000;

let world: RelayWorld;
before(async () => { world = await RelayWorld.open(); });
after(() => world.close());

const connect = (tokens: AgentTokens) => connectMcpClient(world, tokens);

async function signIn(owner: TestOwner, phones: string[]): Promise<AgentTokens> {
  return owner.createAgent(CLAUDE).signIn(owner.cookie, phones);
}

function use(owner: TestOwner, usage: { requests: number; bytes: number }): Promise<void> {
  return world.callObject("OWNER", owner.identity.subject, "recordUsage", { ...usage, durationMs: 0 }, readTestClockMs());
}

const run = (client: Client, device: string, cmd = "pwd") => client.callTool({ name: "exec", arguments: { device, cmd } });

async function readRefusal(call: ReturnType<typeof run>): Promise<string> {
  const { isError, content, structuredContent } = await call as unknown as { isError: boolean; content: { text: string }[]; structuredContent: { reason: string; retry_after_s: number } };
  assert.equal(isError, true);
  assert.equal(structuredContent.reason, "over_limit");
  assert.ok(structuredContent.retry_after_s > 0);
  return content[0].text;
}

test("an MCP client reads which limit was reached, and connects again while over it", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const tokens = await signIn(owner, [phone.id]);
  const client = await connect(tokens);
  assert.deepEqual((await run(client, "pixel")).content, [{ type: "text", text: "Hello from Pixel" }]);
  await use(owner, { requests: 500, bytes: 0 });
  const callsOnPhone = phone.requests.length;

  assert.match(await readRefusal(run(client, "pixel")), DAILY_LIMIT_TEXT);
  assert.match(await readRefusal(run(client, "pixel", "receptor devices")), DAILY_LIMIT_TEXT);
  assert.match(await readRefusal(run(client, "no-such-phone")), DAILY_LIMIT_TEXT);
  assert.equal(phone.requests.length, callsOnPhone);

  const again = await connect(tokens);
  await again.ping();
  assert.deepEqual((await again.listTools()).tools.map(({ name }) => name), ["exec", "view"]);
  assert.match(await readRefusal(run(again, "pixel")), DAILY_LIMIT_TEXT);
});

test("an MCP client reads the monthly data limit", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const tokens = await signIn(owner, [phone.id]);
  await use(owner, { requests: 0, bytes: 1_000_000_000 });
  assert.match(await readRefusal(run(await connect(tokens), "pixel")), DATA_LIMIT_TEXT);
});

test("a call to an offline phone over the limit names the limit", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const client = await connect(await signIn(owner, [phone.id]));
  await phone.goOffline();
  await use(owner, { requests: 500, bytes: 0 });
  assert.match(await readRefusal(run(client, "pixel")), DAILY_LIMIT_TEXT);
});

test("the dashboard still records a refused call, and the next call reads the same limit", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const client = await connect(await signIn(owner, [phone.id]));
  await use(owner, { requests: 500, bytes: 0 });
  await run(client, "pixel", "receptor devices").catch(() => null);
  await run(client, "pixel").catch(() => null);
  const { phones } = await (await owner.get("/api/overview")).json() as { phones: { refusals: Record<string, { count: number }> }[] };
  assert.equal(phones[0].refusals["over_limit"]?.count, 1);
  assert.equal(phone.limitFrames.length, 1);
});

test("an account over its daily limit can still sign a new app in, list its tools and read the limit on the call itself", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  await use(owner, { requests: 500, bytes: 0 });
  const client = await connect(await signIn(owner, [phone.id]));
  assert.deepEqual((await client.listTools()).tools.map(({ name }) => name), ["exec", "view"]);
  assert.match(await readRefusal(run(client, "pixel")), DAILY_LIMIT_TEXT);
  assert.deepEqual(phone.requests.filter(({ path }) => path === "/mcp"), []);
});

test("connecting over and over is slowed down for a minute, and tool calls still go through", async () => {
  const owner = world.createOwner();
  const phone = await owner.addPhone("Pixel");
  const tokens = await signIn(owner, [phone.id]);
  const client = await connect(tokens);
  const ping = () => world.fetch(`${GATEWAY}/mcp`, {
    method: "POST", headers: { Authorization: `Bearer ${tokens.access_token}`, "Content-Type": "application/json" }, body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "ping" }),
  });
  assert.equal((await ping()).status, 200);
  const flood = await Promise.all(Array.from({ length: HANDSHAKES_PER_MINUTE }, async () => (await ping()).status));
  assert.ok(flood.includes(429));
  const slowed = await ping();
  assert.equal(slowed.status, 429);
  assert.equal(slowed.headers.get("Retry-After"), "60");
  assert.deepEqual((await run(client, "pixel")).content, [{ type: "text", text: "Hello from Pixel" }]);
  await world.skipTime(MINUTE_MS + 1000);
  assert.equal((await ping()).status, 200);
});
