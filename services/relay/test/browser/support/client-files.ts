import { rmSync } from "node:fs";
import { mkdtemp } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { buildClient } from "../../../client/bundler/build-client.ts";

let built: Promise<string> | null = null;

async function buildInOwnFolder(): Promise<string> {
  const folder = await mkdtemp(join(tmpdir(), "receptor-client-"));
  process.on("exit", () => rmSync(folder, { recursive: true, force: true }));
  await buildClient(folder);
  return folder;
}

export function buildClientOnce(): Promise<string> {
  built ??= buildInOwnFolder();
  return built;
}
