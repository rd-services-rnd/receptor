import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";
import { GATEWAY } from "./hosts.ts";
import type { RelayWorld } from "./relay-world.ts";
import type { AgentTokens } from "./scripted-agent.ts";

export async function connectMcpClient(world: RelayWorld, tokens: AgentTokens): Promise<Client> {
  const client = new Client({ name: "mcp-test", version: "1" });
  await client.connect(new StreamableHTTPClientTransport(new URL(`${GATEWAY}/mcp`), {
    requestInit: { headers: { Authorization: `Bearer ${tokens.access_token}` } },
    fetch: (url, init) => world.fetch(String(url), init as Parameters<typeof world.fetch>[1]) as unknown as Promise<Response>,
  }));
  return client;
}
