import { GatewaySite } from "./gateway-path.ts";
import { hmacSha256Hex, ID_RE, isRelayZoneHost, isSameHex } from "../shared/logic.ts";

export interface GatewayEnv {
  PUBLIC_HOST?: string;
  ZONE?: string;
  GATEWAY_HOST?: string;
  GATEWAY_ROUTE_KEY?: string;
  DASHBOARD_HOST?: string;
}

export type GatewayTarget = { kind: "gateway"; routeKey: string; site: GatewaySite; origin: string } | { kind: "none" };

export interface GatewayRoute {
  phoneId: string;
  value: string;
}

const TAG_HEX_CHARS = 32;
const ROUTED_VALUE = /^([0-9a-f]{12})\.([0-9a-f]{32})\.(\S+)$/;
const HOST_NAME = /^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/;

export function isGatewayConfigured(env: GatewayEnv): boolean {
  return findGatewayHost(env) !== null && !!env.GATEWAY_ROUTE_KEY;
}

export function parseGatewayTarget(host: string, env: GatewayEnv): GatewayTarget {
  const gatewayHost = findGatewayHost(env);
  if (gatewayHost === null || !isGatewayConfigured(env)) return { kind: "none" };
  const site = findSite(host, gatewayHost, findDashboardHost(env, gatewayHost));
  return site === null ? { kind: "none" } : { kind: "gateway", routeKey: env.GATEWAY_ROUTE_KEY!, site, origin: `https://${host}` };
}

function findSite(host: string, gatewayHost: string, dashboardHost: string | null): GatewaySite | null {
  if (host === gatewayHost) return host === dashboardHost ? GatewaySite.GatewayAndDashboard : GatewaySite.Gateway;
  return host === dashboardHost ? GatewaySite.Dashboard : null;
}

export function findServedDashboardHost(env: GatewayEnv): string | null {
  const gatewayHost = findGatewayHost(env);
  return gatewayHost === null ? null : findDashboardHost(env, gatewayHost);
}

function findDashboardHost(env: GatewayEnv, gatewayHost: string): string | null {
  if (env.PUBLIC_HOST !== undefined) return gatewayHost;
  return env.DASHBOARD_HOST ? parseServedHost(env.DASHBOARD_HOST, env) : gatewayHost;
}

export function buildGatewayOrigin(env: GatewayEnv): string {
  const host = findGatewayHost(env);
  if (host === null) throw new Error("No gateway host");
  return `https://${host}`;
}

function findGatewayHost(env: GatewayEnv): string | null {
  if (env.PUBLIC_HOST !== undefined) return HOST_NAME.test(env.PUBLIC_HOST) ? env.PUBLIC_HOST : null;
  return env.GATEWAY_HOST ? parseServedHost(env.GATEWAY_HOST, env) : null;
}

function parseServedHost(host: string, env: GatewayEnv): string | null {
  return env.ZONE && HOST_NAME.test(host) && !isRelayZoneHost(host, env.ZONE) ? host : null;
}

export async function buildRouteTag(phoneId: string, routeKey: string): Promise<string> {
  return (await hmacSha256Hex(routeKey, `file:${phoneId}`)).slice(0, TAG_HEX_CHARS);
}

export async function buildRoutedValue(phoneId: string, value: string, routeKey: string): Promise<string> {
  return `${phoneId}.${await buildRouteTag(phoneId, routeKey)}.${value}`;
}

export async function parseRoutedValue(routed: string | null | undefined, routeKey: string): Promise<GatewayRoute | null> {
  const m = ROUTED_VALUE.exec(routed?.trim() ?? "");
  if (!m || !ID_RE.test(m[1])) return null;
  const [, phoneId, tag, value] = m;
  return isSameHex(tag, await buildRouteTag(phoneId, routeKey)) ? { phoneId, value } : null;
}

export function findBearer(authorization: string | null): string | null {
  const m = /^Bearer\s+(\S+)$/.exec(authorization?.trim() ?? "");
  return m?.[1] ?? null;
}
