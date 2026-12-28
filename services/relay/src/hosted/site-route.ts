import { legalOrigin } from "../../public-links.json";
import { findOwnerSession, parseOwnerAuth } from "../owner/owner-auth.ts";
import { buildPlanConfig, parseCheckout, parsePortalUrl } from "./checkout.ts";
import type { HostedEnv as Env } from "./index.ts";
import { randomHex } from "../shared/logic.ts";
import { buildPricingPage } from "./site-pages.ts";
import { parseSourceRepository, SitePage, type SiteTarget } from "./site-path.ts";
import { listPlanOffers } from "./plans.ts";

export async function serveSitePage(req: Request, env: Env, { page, origin }: Extract<SiteTarget, { kind: "page" }>): Promise<Response> {
  if (page !== SitePage.Pricing) return Response.redirect(`${legalOrigin}/${page}`, 302);
  const nonce = randomHex(16);
  const sourceUrl = parseSourceRepository(env);
  const checkout = parseCheckout(env);
  const accountId = checkout.kind === "open" ? await findSignedInAccount(req, env, origin) : null;
  const tier = accountId === null ? null : await env.OWNER.get(env.OWNER.idFromName(accountId)).findTier();
  const plan = await buildPlanConfig(checkout, accountId);
  return buildPricingPage({ checkout, plan, tier, offers: listPlanOffers(env), portalUrl: parsePortalUrl(env), sourceUrl }, nonce);
}

async function findSignedInAccount(req: Request, env: Env, origin: string): Promise<string | null> {
  const auth = parseOwnerAuth({ ...env, OWNER_AUTH: "clerk" });
  return auth === null ? null : (await findOwnerSession(req, origin, auth, env))?.accountId ?? null;
}
