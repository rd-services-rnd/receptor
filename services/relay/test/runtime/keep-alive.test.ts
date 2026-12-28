import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { createServer } from "node:net";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";

const RELAY = new URL("../../", import.meta.url).pathname;
const COMPATIBILITY_DATE = "2026-11-01";
const READY_TIMEOUT_MS = 10_000;

function findFreePort(): Promise<number> {
  return new Promise((resolve) => {
    const server = createServer().listen(0, "127.0.0.1", () => {
      const { port } = server.address() as { port: number };
      server.close(() => resolve(port));
    });
  });
}

function buildWorkerdConfig(port: number): string {
  return `using Workerd = import "/workerd/workerd.capnp";
const config :Workerd.Config = (
  services = [(name = "main", worker = (modules = [(name = "worker.js", esModule = embed "keep-alive-worker.js")], compatibilityDate = "${COMPATIBILITY_DATE}"))],
  sockets = [(name = "http", address = "127.0.0.1:${port}", http = (), service = "main")]
);`;
}

async function fetchWhenReady(url: string): Promise<Response> {
  const deadline = Date.now() + READY_TIMEOUT_MS;
  while (true) {
    try {
      return await fetch(url);
    } catch (error) {
      if (Date.now() >= deadline) throw error;
      await new Promise((resolve) => setTimeout(resolve, 50));
    }
  }
}

test("keep-alive lines reach the caller through the real Workers runtime while the phone is quiet", async () => {
  const folder = mkdtempSync(join(tmpdir(), "relay-runtime-"));
  const main = join(RELAY, "test/runtime/keep-alive-worker.ts");
  writeFileSync(join(folder, "wrangler.json"), JSON.stringify({ name: "keep-alive", main, compatibility_date: COMPATIBILITY_DATE }));
  execFileSync(join(RELAY, "node_modules/.bin/wrangler"), ["deploy", "--dry-run", "-c", join(folder, "wrangler.json"), "--outdir", folder], { cwd: folder, stdio: "pipe", env: { ...process.env, WRANGLER_SEND_METRICS: "false" } });
  const port = await findFreePort();
  writeFileSync(join(folder, "config.capnp"), buildWorkerdConfig(port));
  const runtime = spawn(join(RELAY, "node_modules/.bin/workerd"), ["serve", join(folder, "config.capnp")], { stdio: "ignore" });
  try {
    const res = await fetchWhenReady(`http://127.0.0.1:${port}/`);
    const reader = res.body!.pipeThrough(new TextDecoderStream()).getReader();
    let text = "";
    const deadline = setTimeout(() => runtime.kill(), 3_000);
    while (!text.endsWith(":\n\n:\n\n")) {
      const { done, value } = await reader.read();
      if (done) break;
      text += value;
    }
    clearTimeout(deadline);
    assert.equal(text, "data: 1\n\n:\n\n:\n\n");
    await reader.cancel();
  } finally {
    runtime.kill();
    rmSync(folder, { recursive: true, force: true });
  }
});
