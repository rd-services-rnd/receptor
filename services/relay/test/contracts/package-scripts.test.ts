import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

test("the relay package has no script that deploys by hand", () => {
  const scripts: Record<string, string> = JSON.parse(readFileSync(new URL("../../package.json", import.meta.url), "utf8")).scripts;
  for (const [name, command] of Object.entries(scripts)) assert.doesNotMatch(command, /\bdeploy\b/, name);
});
