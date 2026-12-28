import { generateKeyPairSync, randomBytes } from "node:crypto";
import { build } from "esbuild";
import { convertV4MiniflareOptions, Miniflare, Response as WorkerResponse } from "miniflare";
import { experimental_readRawConfig } from "wrangler";
import { buildClientOnce } from "./client-files.ts";
import { buildJwks } from "./sign-in-issuer.ts";
import { CLERK, GATEWAY_HOST, ZONE } from "./hosts.ts";
import { buildWorkerEntry } from "./worker-entry.ts";

const RELAY_FOLDER = new URL("../../../", import.meta.url).pathname;
const DURABLE_OBJECTS = { PHONE: "PhoneDO", OWNER: "OwnerDO", LINK_CODES: "LinkCodesDO", AGENT_SET: "AgentSetDO", APNS_TOKEN: "ApnsTokenDO" };

export interface RelaySetup {
  isHosted?: boolean;
  stateFolder?: string;
  port?: number;
  vars?: Record<string, string>;
}

export const ROUTE_KEY = "test-route-key";

async function bundleRelay(isHosted: boolean): Promise<string> {
  const main = isHosted ? "./src/hosted/index.ts" : "./src/index.ts";
  const { outputFiles } = await build({
    stdin: { contents: buildWorkerEntry(main), resolveDir: RELAY_FOLDER, loader: "js" },
    bundle: true, format: "esm", target: "es2022", conditions: ["workerd"], external: ["cloudflare:*"], write: false, keepNames: true, logLevel: "error",
  });
  return outputFiles[0].text;
}

function readConfig(isHosted: boolean) {
  return experimental_readRawConfig({ config: `${RELAY_FOLDER}${isHosted ? "wrangler.production.toml" : "wrangler.toml"}` }).rawConfig;
}

function buildAssetOptions(isHosted: boolean, directory: string) {
  const { binding, run_worker_first, html_handling, not_found_handling } = readConfig(isHosted).assets!;
  return { directory, binding, run_worker_first, routerConfig: { has_user_worker: true }, assetConfig: { html_handling, not_found_handling } };
}

function buildHostedVars(): Record<string, string> {
  const rawConfig = readConfig(true);
  return {
    ...rawConfig.vars as Record<string, string>,
    ZONE, GATEWAY_HOST, CLERK_ISSUER: CLERK, CLERK_JWKS_URL: `${CLERK}/.well-known/jwks.json`,
  };
}

export async function startRelay({ isHosted = true, vars = {}, stateFolder, port = 0 }: RelaySetup): Promise<{ worker: Miniflare; port: number; bindings: Record<string, string> }> {
  const narrowKey = generateKeyPairSync("ec", { namedCurve: "P-256" }).privateKey.export({ type: "pkcs8", format: "der" }).toString("base64");
  const bindings = {
    ...(isHosted ? buildHostedVars() : { LIMITS_ENABLED: "false" }),
    GATEWAY_ROUTE_KEY: ROUTE_KEY, DEVICE_SET_KEY: randomBytes(32).toString("base64url"), RELAY_NARROW_KEY: narrowKey, ...vars,
  };
  const options = convertV4MiniflareOptions({
    modules: true, script: await bundleRelay(isHosted), compatibilityDate: "2026-11-01", compatibilityFlags: ["enable_request_signal"],
    https: true, host: "127.0.0.1", port, bindings, assets: buildAssetOptions(isHosted, await buildClientOnce()),
    durableObjects: Object.fromEntries(Object.entries(DURABLE_OBJECTS).map(([name, className]) => [name, { className, useSQLite: true }])),
    ratelimits: { FILE_LINK_LIMITER: { namespace_id: "1", simple: { limit: 60, period: 60 } } },
    outboundService: async (request: Request) => {
      const reply = request.url === `${CLERK}/.well-known/jwks.json` ? buildJwks() : null;
      return reply === null ? new WorkerResponse("Not found", { status: 404 }) : WorkerResponse.json(reply);
    },
  });
  const worker = new Miniflare({ ...options, ...(stateFolder === undefined ? {} : { resourcePersistencePath: stateFolder }) });
  return { worker, port: Number((await worker.ready).port), bindings };
}
