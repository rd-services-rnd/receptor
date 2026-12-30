import { appendFileSync } from "node:fs";
import { createInterface } from "node:readline";
import type { ToolSurface } from "../../src/sets/set-protocol.ts";
import { openDevices, PretendServer, type ServedPhones } from "./pretend-server.ts";

const [phones, surface, callsPath] = process.argv.slice(2);
const server = new PretendServer(openDevices(JSON.parse(phones) as ServedPhones), surface as ToolSurface);

for await (const line of createInterface({ input: process.stdin })) {
  if (line.trim() === "") continue;
  const seen = server.calls.length;
  const reply = await server.answer(JSON.parse(line) as Record<string, unknown>);
  for (const call of server.calls.slice(seen)) appendFileSync(callsPath, JSON.stringify(call) + "\n");
  if (reply !== null) process.stdout.write(JSON.stringify(reply) + "\n");
}
