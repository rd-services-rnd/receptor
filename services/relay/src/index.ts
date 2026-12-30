import relayProtocol from "../../../protocol/relay.json";
import { canServePhoneAgents, servePhoneAdditionFinish, servePhoneAdditionStart, servePhoneAgents } from "./api/phone-agents.ts";
import { findMatchingPublicKey } from "./owner/narrow-command.ts";
import { canEnrolOwner } from "./owner/owner-auth.ts";
import type { Env } from "./env.ts";
import { buildJsonReply, NO_STORE } from "./shared/json-reply.ts";
import { buildPkceChallenge, isControlHost, type PhoneBearer, randomHex, sha256Hex } from "./shared/logic.ts";
import { type ControlInput, type ControlRoute, parseControlInput, parseControlRoute } from "./control/control-input.ts";
import { parseRelayVersion } from "./control/version.ts";
import { readJsonUpTo } from "./gateway/forward-input.ts";
import { serveGateway } from "./gateway/gateway-handler.ts";
import { buildGatewayOrigin, isGatewayConfigured, parseGatewayTarget } from "./gateway/gateway-route.ts";
import { type EnrolGrant, EnrolRefusal } from "./owner/enrol-grant.ts";
import { isAccountFull, linkAccountPhone } from "./owner/owner-phone.ts";
import { MCP_PATH } from "./gateway/gateway-path.ts";
import { LINK_CODE_TTL_MS } from "./owner/link-code.ts";
import { buildApkObjectName, buildRuntimeApkObjectName, buildSandboxApkObjectName, serveUpdateApk, serveUpdateFeed } from "./control/update-feed.ts";

const PHONE_SECRET_BYTES = 32;
const CONTROL_BODY_MAX_BYTES = 8 * 1024;
const BODY_MAX_BYTES: Partial<Record<ControlRoute, number>> = {
  "enrol": CONTROL_BODY_MAX_BYTES,
  "phone-push-token-put": CONTROL_BODY_MAX_BYTES,
  "phone-activity-token-put": CONTROL_BODY_MAX_BYTES,
  "phone-addition": CONTROL_BODY_MAX_BYTES,
  "phone-addition-finish": 64 * 1024,
};

export { AgentSetDO } from "./sets/agent-set.ts";
export { ApnsTokenDO } from "./phone/shared-apns-token.ts";
export { PhoneDO } from "./phone/phone.ts";
export { OwnerDO } from "./owner/owner.ts";
export { LinkCodesDO } from "./owner/link-codes.ts";

export default {
  async fetch(req: Request, env: Env, ctx?: ExecutionContext): Promise<Response> {
    if (ctx) env = { ...env, waitForPhoneAccess: task => ctx.waitUntil(task) };
    const url = new URL(req.url);
    const gateway = parseGatewayTarget(url.hostname, env);
    const route = parseControlRoute(url.pathname, req.method);
    if (env.PUBLIC_HOST !== undefined) {
      if (gateway.kind !== "gateway" || url.origin !== gateway.origin) return new Response("Not found", { status: 404 });
      if (url.pathname === relayProtocol.discovery.path) {
        if (req.method !== "GET" || url.search) return new Response("Not found", { status: 404 });
        const publicKey = await findMatchingPublicKey(env);
        if (!publicKey) return new Response(null, { status: 503, headers: NO_STORE });
        return buildJsonReply({ version: relayProtocol.discovery.version, origin: gateway.origin, publicKey }, 200, NO_STORE);
      }
      if (route === "home" || route === "missing") return serveGateway(req, url, env, gateway);
    } else {
      if (gateway.kind === "gateway") return serveGateway(req, url, env, gateway);
      if (!isControlHost(url.hostname, env.ZONE, env.CONTROL_LABEL)) return new Response("Not found", { status: 404 });
    }
    if (!env.UPDATES && route.startsWith("updates-")) return new Response("Not found", { status: 404 });
    const maxBytes = BODY_MAX_BYTES[route];
    const body = maxBytes === undefined ? null : await readJsonUpTo(req, maxBytes);
    const input = parseControlInput(route, url.pathname, req.headers.get("Authorization"), body, { isGatewayConfigured: isGatewayConfigured(env) });
    return control(req, url, env, input);
  },
} satisfies ExportedHandler<Env>;

function phone(env: Env, id: string) {
  return env.PHONE.get(env.PHONE.idFromName(id));
}

async function control(req: Request, url: URL, env: Env, input: ControlInput): Promise<Response> {
  switch (input.kind) {
    case "refused": return typeof input.body === "string" ? new Response(input.body, { status: input.status }) : buildJsonReply(input.body, input.status);
    case "home": return new Response("Receptor relay\n");
    case "version": return buildJsonReply(parseRelayVersion(env));
    case "enrol-gateway": return enrolGateway(url, env, input.grant);
    case "phone": return phone(env, input.id).fetch(req);
    case "phone-link-code": {
      if (env.OWNER_AUTH === "none" || !isGatewayConfigured(env)) return new Response("Not found", { status: 404 });
      const issued = await phone(env, input.bearer.id).createLinkCode(input.bearer.secret);
      return issued ? buildJsonReply({ code: issued.code, expiresInSeconds: LINK_CODE_TTL_MS / 1000 }) : unknownPhone();
    }
    case "phone-agents":
    case "phone-addition":
    case "phone-addition-finish": return canServePhoneAgents(env) ? await servePhoneAgentsCall(env, input) ?? unknownPhone() : new Response("Not found", { status: 404 });
    case "updates-feed": return await isEnrolled(env, input.bearer) ? serveUpdateFeed(env.UPDATES!) : unknownPhone();
    case "updates-apk": return await isEnrolled(env, input.bearer) ? serveUpdateApk(env.UPDATES!, buildApkObjectName(input.build)) : unknownPhone();
    case "updates-runtime": return await isEnrolled(env, input.bearer) ? serveUpdateApk(env.UPDATES!, buildRuntimeApkObjectName(input.build)) : unknownPhone();
    case "updates-sandbox": return await isEnrolled(env, input.bearer) ? serveUpdateApk(env.UPDATES!, buildSandboxApkObjectName(input.slot, input.build)) : unknownPhone();
    case "phone-delete": {
      const deleted = await phone(env, input.bearer.id).deletePhone(input.bearer.secret);
      return phoneChangeReply(deleted);
    }
    case "phone-activity-token-put":
    case "phone-push-token-put": {
      const saved = await phone(env, input.bearer.id).savePushToken(input.bearer.secret, input.token);
      return phoneChangeReply(saved);
    }
    case "phone-activity-token-delete":
    case "phone-push-token-delete": {
      const cleared = await phone(env, input.bearer.id).clearPushToken(input.bearer.secret, input.kind === "phone-activity-token-delete");
      return phoneChangeReply(cleared);
    }
  }
}

function servePhoneAgentsCall(env: Env, input: Extract<ControlInput, { kind: "phone-agents" | "phone-addition" | "phone-addition-finish" }>): Promise<Response | null> {
  switch (input.kind) {
    case "phone-agents": return servePhoneAgents(env, input.bearer);
    case "phone-addition": return servePhoneAdditionStart(env, input.bearer, input.agentId, input.device);
    case "phone-addition-finish": return servePhoneAdditionFinish(env, input.bearer, input.agentId, input.answer);
  }
}

async function enrolGateway(url: URL, env: Env, grant: EnrolGrant): Promise<Response> {
  if (env.PUBLIC_HOST !== undefined) {
    if (!await canEnrolOwner(env, grant.accountId)) return buildJsonReply({ error: EnrolRefusal.SignInAgain }, 403);
  }
  const owner = env.OWNER.get(env.OWNER.idFromName(grant.accountId));
  const linkChoice = await owner.takeEnrolGrant(await sha256Hex(grant.secret), await buildPkceChallenge(grant.verifier), Date.now());
  if (linkChoice === null || isAccountFull(await owner.listPhones(), linkChoice)) return buildJsonReply({ error: EnrolRefusal.SignInAgain }, 403);
  const secret = randomHex(PHONE_SECRET_BYTES);
  const id = await createPhone(env, await sha256Hex(secret));
  if ((await linkAccountPhone(env, grant.accountId, id, linkChoice, grant.joinsAgents)).kind !== "linked") {
    await phone(env, id).retire();
    return buildJsonReply({ error: EnrolRefusal.SignInAgain }, 403);
  }
  return buildJsonReply({ id, secret, host: env.PUBLIC_HOST ?? `${id}.${env.ZONE}`, url: `${buildGatewayOrigin(env)}${MCP_PATH}`, socket: `wss://${url.host}/v1/phone` });
}

function isEnrolled(env: Env, bearer: PhoneBearer): Promise<boolean> {
  return phone(env, bearer.id).isEnrolled(bearer.secret);
}

function phoneChangeReply(changed: boolean): Response {
  return changed ? new Response(null, { status: 204 }) : unknownPhone();
}

function unknownPhone(): Response {
  return new Response("Unknown phone", { status: 401 });
}

const PHONE_ID_ATTEMPTS = 3;

async function createPhone(env: Env, secretHash: string): Promise<string> {
  for (let attempt = 0; attempt < PHONE_ID_ATTEMPTS; attempt++) {
    const id = randomHex(6);
    if (await phone(env, id).init(id, secretHash)) return id;
  }
  throw new Error("No free phone id");
}
