import type { Env } from "../env.ts";
import { markSignInStart } from "../approval/sign-in-start.ts";
import { PagePath } from "../api/owner-api.ts";
import { buildTooLargeReply, readBodyText } from "../gateway/forward-input.ts";
import { serveMissingDashboardPage } from "../dashboard/dashboard-page.ts";
import { GatewaySite } from "../gateway/gateway-path.ts";
import type { GatewayTarget } from "../gateway/gateway-route.ts";
import { buildJsonReply, isJsonType, NO_STORE } from "../shared/json-reply.ts";
import { findOwnerSession, type OwnerAuth, parseOwnerAuth } from "./owner-auth.ts";
import { buildMessagePage } from "./owner-pages.ts";
import { AnswerKind, BodyKind, OriginRule, OWNER_ROUTES, type OwnerRoute, SessionNeed, UnreadableBody } from "./owner-routes.ts";
import { matchesRoutePath } from "./route-pattern.ts";
import { buildSignInRedirect } from "./owner-sign-in.ts";

const FORM_TYPE = "application/x-www-form-urlencoded";
const HTML_TYPE = "text/html";
const UNSUPPORTED_TYPE = 415;

type Gateway = Extract<GatewayTarget, { kind: "gateway" }>;

function listRoutes(url: URL, site: Gateway["site"]): OwnerRoute[] {
  return OWNER_ROUTES.filter((route) => matchesRoutePath(route.path, url.pathname) && route.sites.includes(site));
}

export async function serveOwnerRequest(req: Request, url: URL, env: Env, { origin, routeKey, site }: Gateway): Promise<Response | null> {
  const routes = listRoutes(url, site);
  if (routes.length === 0) return null;
  const route = routes.find(({ method }) => method === req.method);
  if (route === undefined) {
    const allow = routes.map(({ method }) => method).join(", ");
    return new Response(`Use ${allow}`, { status: 405, headers: { Allow: allow } });
  }
  if (route.origin === OriginRule.SameOrigin && req.headers.get("Origin") !== origin) return buildRefusal(route, 403, "wrong_origin");
  if (!hasReadableType(route.body, req.headers.get("Content-Type"))) return buildRefusal(route, UNSUPPORTED_TYPE, "unreadable_request");
  const auth = parseOwnerAuth(env);
  if (auth === null) return buildMessagePage(503, "Sign-in isn't available", "Try again later.");
  if (auth.kind === "none" && route.need === SessionNeed.Dashboard) return new Response("Not found", { status: 404 });
  const isSessionNeeded = needsSession(route.need, auth);
  const session = isSessionNeeded ? await findOwnerSession(req, origin, auth, env) : null;
  if (isSessionNeeded && session === null) return route.answers === AnswerKind.Json ? buildJsonReply({ error: "sign_in_required" }, 401, NO_STORE) : buildSignInRedirect(req, url, toPageAfterSignIn(markSignInStart(req, url), site));
  const body = route.body === BodyKind.None ? "" : await readBodyText(req);
  if (body === null) return buildTooLargeReply();
  try {
    return await route.serve({ req, url, env, origin, routeKey, auth, isPage: buildPageCheck(site), session }, body);
  } catch (error) {
    if (error instanceof UnreadableBody) return buildRefusal(route, 400, "unreadable_request");
    throw error;
  }
}

export async function serveMissingPage(req: Request, url: URL, env: Env, { origin, routeKey, site }: Gateway): Promise<Response | null> {
  if (site === GatewaySite.Gateway || req.method !== "GET" || !(req.headers.get("Accept") ?? "").includes(HTML_TYPE)) return null;
  const auth = parseOwnerAuth(env);
  const session = auth === null || auth.kind === "none" ? null : await findOwnerSession(req, origin, auth, env);
  if (auth === null || session === null) return buildMessagePage(404, "Page not found", "Check the address.");
  return serveMissingDashboardPage({ req, url, env, origin, routeKey, auth, isPage: buildPageCheck(site), session });
}

function toPageAfterSignIn({ pathname, search }: URL, site: GatewaySite): string {
  return buildPageCheck(site)(pathname) ? pathname + search : PagePath.Agents;
}

function buildPageCheck(site: GatewaySite): (pathname: string) => boolean {
  return (pathname) => OWNER_ROUTES.some(({ method, path, answers, need, sites }) =>
    matchesRoutePath(path, pathname) && method === "GET" && answers === AnswerKind.Page && need !== SessionNeed.None && sites.includes(site));
}

function needsSession(need: SessionNeed, auth: OwnerAuth): boolean {
  return need === SessionNeed.UnlessSetupKey ? auth.kind !== "none" : need !== SessionNeed.None;
}

function hasReadableType(body: BodyKind, type: string | null): boolean {
  if (body === BodyKind.Json) return isJsonType(type);
  return body === BodyKind.None || (type ?? "").split(";")[0].trim().toLowerCase() === FORM_TYPE;
}

function buildRefusal(route: OwnerRoute, status: number, error: string): Response {
  if (route.answers === AnswerKind.Json) return buildJsonReply({ error }, status, NO_STORE);
  return buildMessagePage(status, "Nothing changed", "This request didn't come from a Receptor page. Open the page again and try once more.");
}
