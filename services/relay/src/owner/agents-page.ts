import { PagePath } from "../api/owner-api.ts";
import { findServedDashboardHost } from "../gateway/gateway-route.ts";
import { buildMessagePage } from "./owner-pages.ts";
import type { OwnerRequest } from "./owner-request.ts";

export function serveAgentsOnDashboard({ env, auth }: OwnerRequest): Response {
  if (auth.kind === "none") return buildMessagePage(404, "Manage phones", "Choose phones when you connect your agent.");
  const host = findServedDashboardHost(env);
  if (host === null) return new Response("Not found", { status: 404 });
  return new Response(null, { status: 302, headers: { Location: `https://${host}${PagePath.Agents}`, "Cache-Control": "no-store" } });
}
