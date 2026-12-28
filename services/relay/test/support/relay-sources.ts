import { readdirSync, readFileSync, statSync } from "node:fs";

export function listRelaySources(): [string, string][] {
  const dir = new URL("../../src/", import.meta.url);
  return readdirSync(dir, { recursive: true, encoding: "utf8" })
    .filter((name) => statSync(new URL(name, dir)).isFile())
    .map((name) => [name, readFileSync(new URL(name, dir), "utf8")]);
}
