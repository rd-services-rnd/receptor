import { legalRedirectHost } from "../../public-links.json";
import { findServedDashboardHost, type GatewayEnv } from "../gateway/gateway-route.ts";

export interface SiteEnv extends GatewayEnv {
  SITE_ENABLED?: string;
  SOURCE_REPOSITORY_URL?: string;
}

export enum SitePage {
  Pricing = "pricing",
  Terms = "terms",
  Privacy = "privacy",
}

export const PRICING_PATH = "/pricing";
export const TERMS_PATH = "/terms";
export const PRIVACY_PATH = "/privacy";

const SITE_PATHS: Record<string, SitePage> = {
  [PRICING_PATH]: SitePage.Pricing,
  [TERMS_PATH]: SitePage.Terms,
  [PRIVACY_PATH]: SitePage.Privacy,
};

export type SiteTarget = { kind: "page"; page: SitePage; origin: string } | { kind: "none" };

const SOURCE_REPOSITORY = /^https:\/\/github\.com\/[A-Za-z0-9-]{1,39}\/[A-Za-z0-9._-]{1,100}$/;

export function parseSiteTarget(method: string, hostname: string, pathname: string, env: SiteEnv): SiteTarget {
  if ((method !== "GET" && method !== "HEAD") || !Object.hasOwn(SITE_PATHS, pathname)) return { kind: "none" };
  const host = hostname.toLowerCase().replace(/:443$/, "");
  const page = SITE_PATHS[pathname];
  if (host !== findServedDashboardHost(env)) return { kind: "none" };
  if (page === SitePage.Pricing ? env.SITE_ENABLED !== "true" : host !== legalRedirectHost) return { kind: "none" };
  return { kind: "page", page, origin: `https://${host}` };
}

export function parseSourceRepository(env: SiteEnv): string | null {
  const url = env.SOURCE_REPOSITORY_URL;
  return url && SOURCE_REPOSITORY.test(url) ? url : null;
}
