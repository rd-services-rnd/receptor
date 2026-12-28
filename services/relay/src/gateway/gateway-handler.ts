import { serveTransfer, TRANSFER_PATH } from "../sets/set-transfer.ts";
import { serveSetMcp } from "../sets/set-routing.ts";
import { ToolSurface } from "../sets/set-protocol.ts";
import { exchangeSetGrant, isSetCredential, readSetAccess } from "../sets/set-oauth.ts";
import { findSetSecret } from "../sets/set-seal.ts";
import type { Env } from "../env.ts";
import { buildTooLargeReply, readBodyText } from "./forward-input.ts";
import { type GatewayTarget, findBearer } from "./gateway-route.ts";
import { serveMissingPage, serveOwnerRequest } from "../owner/owner-entry.ts";
import { GatewayPath, NAMED_TOOLS_PATH, buildWrongMethodReply, parseGatewayPath } from "./gateway-path.ts";
import { serveFileLink } from "./gateway-files.ts";
import { serveClientDocument, serveDiscovery, serveRegister } from "./gateway-clients.ts";
import { buildResourceChallenge } from "./gateway-discovery.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { sha256Hex } from "../shared/logic.ts";

const ROUTED_FIELD_BY_GRANT: Record<string, "code" | "refresh_token" | undefined> = {
  authorization_code: "code",
  refresh_token: "refresh_token",
};

export async function serveGateway(req: Request, url: URL, env: Env, target: Extract<GatewayTarget, { kind: "gateway" }>): Promise<Response> {
  const { routeKey, site, origin } = target;
  if (url.pathname.startsWith(TRANSFER_PATH) && parseGatewayPath("GET", url.pathname, site).kind === "path") {
    const secret = findSetSecret(env);
    if (secret) return serveTransfer(req, url, env, routeKey, secret);
  }
  const owned = await serveOwnerRequest(req, url, env, target);
  if (owned !== null) return owned;
  const input = parseGatewayPath(req.method, url.pathname, site);
  if (input.kind === "missing") return await serveMissingPage(req, url, env, target) ?? new Response("Not found", { status: 404 });
  if (input.kind === "wrong-method") return buildWrongMethodReply(url.pathname, input.allow);
  switch (input.path) {
    case GatewayPath.Mcp: return serveMcp(req, env, origin, url.pathname);
    case GatewayPath.Token: return serveToken(req, url, env);
    case GatewayPath.Register: return serveRegisterBody(req, origin, routeKey);
    case GatewayPath.Client: return serveClientDocument(url.pathname, origin, routeKey);
    case GatewayPath.Discovery: return serveDiscovery(url.pathname, origin);
    case GatewayPath.Download:
    case GatewayPath.UploadPage:
    case GatewayPath.Upload: return serveFileLink(req, url, env, routeKey, origin, input.path);
  }
}

async function serveRegisterBody(req: Request, origin: string, routeKey: string): Promise<Response> {
  const body = await readBodyText(req);
  return body === null ? buildTooLargeReply() : serveRegister(body, origin, routeKey);
}

const RECONNECT = "Reconnect";

async function serveMcp(req: Request, env: Env, origin: string, mcpPath: string): Promise<Response> {
  const surface = mcpPath === NAMED_TOOLS_PATH ? ToolSurface.Named : ToolSurface.Commands;
  const secret = findSetSecret(env);
  const token = findBearer(req.headers.get("Authorization"));
  if (!token) return buildUnauthorizedReply(origin, mcpPath);
  if (!secret || !isSetCredential(token)) return buildUnauthorizedReply(origin, mcpPath, RECONNECT);
  const grant = await readSetAccess(secret, origin, token);
  if (!grant) return buildUnauthorizedReply(origin, mcpPath, RECONNECT);
  const body = await readBodyText(req);
  if (body === null) return buildTooLargeReply();
  return await serveSetMcp(env, grant, await sha256Hex(token), req.headers, new URL(req.url), body, req.signal, surface) ?? buildUnauthorizedReply(origin, mcpPath, RECONNECT);
}

async function serveToken(req: Request, url: URL, env: Env): Promise<Response> {
  const body = await readBodyText(req);
  if (body === null) return buildTooLargeReply();
  const form = new URLSearchParams(body);
  const field = ROUTED_FIELD_BY_GRANT[form.get("grant_type") ?? ""];
  const token = field ? form.get(field) : null;
  const secret = findSetSecret(env);
  if (secret && field && isSetCredential(token)) return exchangeSetGrant(env, secret, url.origin, form, field, token);
  return buildInvalidGrantReply(token ? RECONNECT : undefined);
}

function buildInvalidGrantReply(description = "This code or token isn't for a phone on this address"): Response {
  return buildJsonReply({ error: "invalid_grant", error_description: description }, 400, NO_STORE);
}

function buildUnauthorizedReply(origin: string, mcpPath: string, description = "This token isn't for a phone on this address"): Response {
  return buildJsonReply({ error: "invalid_token", error_description: description }, 401, { "WWW-Authenticate": buildResourceChallenge(origin, mcpPath) });
}
