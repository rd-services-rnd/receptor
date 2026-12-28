import assert from "node:assert/strict";
import { createHash, randomBytes } from "node:crypto";
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const relay = fileURLToPath(new URL("../services/relay/", import.meta.url));
const require = createRequire(join(relay, "package.json"));
const { Miniflare, convertV4MiniflareOptions } = require("miniflare");
const { experimental_readRawConfig } = require("wrangler");
const { rawConfig: config } = experimental_readRawConfig({ config: join(relay, "wrangler.toml") });
const host = "relay.owner.workers.dev";
const origin = "https://" + host;
const setup = fileURLToPath(new URL("setup-relay.mjs", import.meta.url));

async function check(mode, home, script) {
  execFileSync(process.execPath, [setup, host, mode], { env: { HOME: home, PATH: "" }, stdio: "ignore" });
  const read = name => readFileSync(join(home, ".receptor", host, name), "utf8").trim();
  const bindings = { ...config.vars, ...JSON.parse(read("bindings.json")) };
  assert.equal(Buffer.from(bindings.DEVICE_SET_KEY, "base64url").length, 32);
  let outbound = 0;
  const worker = new Miniflare(convertV4MiniflareOptions({ workers: [{
    name: "relay", modules: true, script, compatibilityDate: config.compatibility_date, bindings,
    durableObjects: Object.fromEntries(config.durable_objects.bindings.map(b => [b.name, { className: b.class_name, useSQLite: true }])),
    outboundService: () => { outbound++; throw Error("Outbound requests blocked"); },
  }] }));
  try {
    const request = (path, options) => worker.dispatchFetch(origin + path, { redirect: "manual", ...options });
    const discovery = await (await request("/.well-known/receptor-relay")).json();
    assert.equal(discovery.origin, origin);
    assert.equal(read("link"), "app.receptor.broker://relay/v1/" + host + "/" + Buffer.from(discovery.publicKey, "base64").toString("base64url"));
    const verifier = randomBytes(32).toString("base64url");
    const path = "/enrol?challenge=" + createHash("sha256").update(verifier).digest("base64url");
    const key = read(mode === "key" ? "owner-key" : "setup-key");
    const form = { method: "POST", headers: { Origin: origin, "Content-Type": "application/x-www-form-urlencoded" }, body: "key=" + key };
    let page;
    if (mode === "key") {
      const redirect = await request(path);
      assert.equal(redirect.status, 302);
      const login = await request(redirect.headers.get("location"), form);
      assert.equal(login.status, 303);
      const cookie = login.headers.get("set-cookie").split(";")[0];
      page = await request(path, { method: "POST", headers: { Origin: origin, "Content-Type": "application/x-www-form-urlencoded", cookie }, body: "link=new" });
    } else {
      assert.equal((await request("/activity")).status, 404);
      page = await request(path, form);
    }
    const href = /href="(app\.receptor\.broker:\/\/enrol\?[^"]+)"/.exec(await page.text());
    assert.ok(href);
    const grant = new URL(href[1].replaceAll("&amp;", "&")).searchParams.get("enrolGrant");
    const enrol = () => request("/v1/enrol", { method: "POST", body: JSON.stringify({ kind: "gateway", grant, verifier }) });
    const enrolled = await enrol();
    assert.equal(enrolled.status, 200);
    assert.equal((await enrolled.json()).url, origin + "/mcp");
    assert.equal((await enrol()).status, 403);
    assert.equal((await request("/mcp", { method: "POST" })).status, 401);
    assert.equal(outbound, 0);
    console.log(mode, "discovery, sign-in, enrolment, grant replay and anonymous refusal passed offline");
  } finally {
    await worker.dispose();
  }
}

const root = mkdtempSync(join(tmpdir(), "relay-setup-"));
try {
  execFileSync(join(relay, "node_modules/.bin/wrangler"), ["deploy", "--dry-run", "--outdir", root], {
    cwd: relay, env: { ...process.env, WRANGLER_SEND_METRICS: "false" },
  });
  const script = readFileSync(join(root, "index.js"), "utf8");
  for (const mode of ["key", "none"]) await check(mode, join(root, mode), script);
} finally {
  rmSync(root, { recursive: true, force: true });
}
