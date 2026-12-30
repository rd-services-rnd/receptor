import { appendFileSync } from "node:fs";
import { createInterface } from "node:readline";
import { ToolSurface } from "../../src/sets/set-protocol.ts";
import { readPhoneFile, readRecordedAnswers } from "./phone-file.ts";
import { PretendPhone } from "./pretend-phone.ts";
import { PretendServer } from "./pretend-server.ts";

const [name, setup, surface, callsPath] = process.argv.slice(2);
const file = readPhoneFile(name);
const phone = new PretendPhone(file, readRecordedAnswers(file.system), setup);
const server = new PretendServer(phone, "phone", file.system, surface === ToolSurface.Named ? ToolSurface.Named : ToolSurface.Commands);

for await (const line of createInterface({ input: process.stdin })) {
  if (line.trim() === "") continue;
  const seen = phone.calls.length;
  const reply = await server.answer(JSON.parse(line) as Record<string, unknown>);
  for (const call of phone.calls.slice(seen)) appendFileSync(callsPath, JSON.stringify(call) + "\n");
  if (reply !== null) process.stdout.write(JSON.stringify(reply) + "\n");
}
