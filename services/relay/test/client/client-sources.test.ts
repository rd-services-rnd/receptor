import { readdirSync, readFileSync } from "node:fs";
import { test } from "node:test";
import assert from "node:assert/strict";

const CLIENT = new URL("../../client/src/", import.meta.url);

function listFilesWith(pattern: RegExp): string[] {
  return readdirSync(CLIENT, { recursive: true, encoding: "utf8" }).filter((name) => /\.tsx?$/.test(name) && pattern.test(readFileSync(new URL(name, CLIENT), "utf8")));
}

test("the dashboard never turns text into markup or code", () => {
  assert.deepEqual(listFilesWith(/dangerouslySetInnerHTML|innerHTML|outerHTML|insertAdjacentHTML|document\.write|\beval\(|new Function/), []);
});

test("the browser keeps only the chosen appearance, never a phone's Activity or agents", () => {
  assert.deepEqual(listFilesWith(/localStorage|sessionStorage|indexedDB|document\.cookie|\bcaches\./), ["theme/theme-choice.ts"]);
});
