import { test } from "node:test";
import assert from "node:assert/strict";
import { registerHooks } from "node:module";
import { parseRelayVersion } from "../../src/control/version.ts";

const hooks = registerHooks({
  resolve(specifier, context, next) {
    return specifier === "cloudflare:workers"
      ? { url: "data:text/javascript,export class DurableObject {}", shortCircuit: true }
      : next(specifier, context);
  },
});
const { default: worker } = await import("../../src/hosted/index.ts");
hooks.deregister();

const deployed = {
  COMMIT: "0123456789abcdef0123456789abcdef01234567",
  BUNDLE_SHA256: "a".repeat(64),
  DEPLOYED_AT: "2026-11-15T10:00:00Z",
  RUN_URL: "https://github.com/owner/repo/actions/runs/123/attempts/2",
};
const controlEnv = { ZONE: "example.test", CONTROL_LABEL: "api" };

test("a CI deploy reports its commit, bundle hash, time and run", () => {
  assert.deepEqual(parseRelayVersion(deployed), {
    source: "ci",
    commit: deployed.COMMIT,
    bundleSha256: deployed.BUNDLE_SHA256,
    deployedAt: deployed.DEPLOYED_AT,
    runUrl: deployed.RUN_URL,
  });
});

test("a deploy without every well-formed value reports itself as unrecorded", () => {
  assert.deepEqual(parseRelayVersion({}), { source: "unrecorded" });
  const broken: Record<string, string>[] = [
    { COMMIT: "0123456" },
    { COMMIT: deployed.COMMIT.toUpperCase() },
    { BUNDLE_SHA256: "a".repeat(63) },
    { DEPLOYED_AT: "15 Nov 2026" },
    { RUN_URL: "https://example.test/actions/runs/1" },
    { RUN_URL: "" },
  ];
  for (const change of broken) assert.deepEqual(parseRelayVersion({ ...deployed, ...change }), { source: "unrecorded" }, JSON.stringify(change));
});

test("GET /v1/version on the control host answers the deployed version as JSON", async () => {
  const res = await worker.fetch(new Request("https://api.example.test/v1/version"), { ...controlEnv, ...deployed });
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("Content-Type"), "application/json");
  assert.deepEqual(await res.json(), parseRelayVersion(deployed));
});

test("/v1/version answers only GET on the control host", async () => {
  const post = await worker.fetch(new Request("https://api.example.test/v1/version", { method: "POST" }), { ...controlEnv, ...deployed });
  assert.equal(post.status, 404);
  const local = await worker.fetch(new Request("https://api.example.test/v1/version"), controlEnv);
  assert.deepEqual(await local.json(), { source: "unrecorded" });
});
