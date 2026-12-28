import type { Plans } from "../api/plans.ts";
import type { Checkout, PlanOffer } from "../api/owner-api.ts";
import { toUsageLimits } from "../api/overview.ts";
import { PAID_TIERS, type PaidTier, parsePaidLimits } from "../usage/tier.ts";
import { type CheckoutEnv, type CheckoutState, listCheckoutPolicy, PADDLE_JS_URL, parseCheckout, parsePortalUrl } from "./checkout.ts";
import { buildBilledAccountData } from "./billing-account.ts";
import { TAX_NOTE } from "./plan-section.ts";
import { BillingInterval, type PlanPriceIds, PRICE_TEXT, TIER_NAMES } from "./plans.ts";

export function buildPlans(env: CheckoutEnv): Plans {
  return {
    checkoutSources: listCheckoutPolicy(parseCheckout(env)),
    toName: (tier) => TIER_NAMES[tier],
    build: async (tier, accountId) => {
      const checkout = parseCheckout(env);
      const priceIds = checkout.kind === "open" ? checkout.paddle.priceIds : null;
      return {
        current: tier,
        offers: PAID_TIERS.map((offered) => toOffer(offered, env, priceIds)),
        taxNote: TAX_NOTE,
        portalUrl: parsePortalUrl(env),
        checkout: await buildCheckout(checkout, accountId),
      };
    },
  };
}

function toOffer(tier: PaidTier, env: CheckoutEnv, priceIds: PlanPriceIds | null): PlanOffer {
  const limits = parsePaidLimits(tier, env);
  return {
    tier,
    name: TIER_NAMES[tier],
    limits: limits.kind === "set" ? toUsageLimits(limits.limits) : null,
    prices: Object.values(BillingInterval).map((interval) => ({ interval, text: PRICE_TEXT[tier][interval], priceId: priceIds?.[tier][interval] ?? null })),
  };
}

async function buildCheckout(checkout: CheckoutState, accountId: string): Promise<Checkout | null> {
  if (checkout.kind === "coming-soon") return null;
  const { environment, clientToken } = checkout.paddle;
  return { scriptUrl: PADDLE_JS_URL, environment, clientToken, customData: await buildBilledAccountData(accountId, checkout.accountKey) };
}
