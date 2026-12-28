import { PagePath } from "../api/owner-api.ts";
import { DELETE_ACCOUNT_PATH, SIGNIN_PATH } from "../gateway/gateway-path.ts";
import { buildDeleteAccountPage, type PageSources } from "../owner/owner-pages.ts";
import type { SignedInRequest } from "../owner/owner-request.ts";
import { randomHex } from "../shared/logic.ts";

export const DELETE_ACCOUNT_QUERY = "delete-account";
export const SHELL_PATH = "/dashboard.html";

const DELETE_ACCOUNT_SIGN_IN = `${SIGNIN_PATH}?next=${encodeURIComponent(DELETE_ACCOUNT_PATH)}`;
const NO_SOURCES: PageSources = { scriptSrc: [], connectSrc: [], frameSrc: [] };

export function serveDeleteAccountPage({ auth, session }: SignedInRequest): Response {
  if (auth.kind !== "clerk") return new Response("Not found", { status: 404 });
  return buildDeleteAccountPage(auth.signIn, session.accountId, session.accountLabel, DELETE_ACCOUNT_SIGN_IN, randomHex(16));
}

export function serveDashboard(request: SignedInRequest): Promise<Response> {
  return serveShell(request, 200);
}

export function serveMissingDashboardPage(request: SignedInRequest): Promise<Response> {
  return serveShell(request, 404);
}

export function serveFirstDashboardPage(request: SignedInRequest): Response | Promise<Response> {
  if (request.url.searchParams.get(DELETE_ACCOUNT_QUERY) !== "1") return serveDashboard(request);
  return new Response(null, { status: 302, headers: { Location: DELETE_ACCOUNT_PATH, "Cache-Control": "no-store" } });
}

async function serveShell({ env, url }: SignedInRequest, status: number): Promise<Response> {
  const shell = await env.ASSETS.fetch(new URL(SHELL_PATH, url));
  if (!shell.ok) throw new Error("The dashboard's files are missing from this deploy");
  const sources = url.pathname === PagePath.Plan ? env.plans?.checkoutSources ?? NO_SOURCES : NO_SOURCES;
  return new Response(shell.body, {
    status,
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store",
      "Content-Security-Policy": buildDashboardPolicy(sources),
      "Referrer-Policy": "same-origin",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function buildDashboardPolicy({ scriptSrc, connectSrc, frameSrc }: PageSources): string {
  return [
    "default-src 'none'",
    ["script-src 'self'", ...scriptSrc].join(" "),
    "style-src 'self'",
    ["connect-src 'self'", ...connectSrc].join(" "),
    "img-src 'self' data:",
    ...(frameSrc.length > 0 ? [["frame-src", ...frameSrc].join(" ")] : []),
    "form-action 'self'",
    "frame-ancestors 'none'",
    "base-uri 'none'",
  ].join("; ");
}
