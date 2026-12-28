import { BYTES_PER_GB, type FairUseLimits } from "../usage/limits.ts";
import { PAID_TIERS, type PaidTier, parsePaidLimits, Tier, type TierEnv } from "../usage/tier.ts";

export enum BillingInterval {
  Monthly = "monthly",
  Yearly = "yearly",
}

export interface PlanPriceEnv {
  PADDLE_PLUS_MONTHLY_PRICE_ID?: string;
  PADDLE_PLUS_YEARLY_PRICE_ID?: string;
  PADDLE_PRO_MONTHLY_PRICE_ID?: string;
  PADDLE_PRO_YEARLY_PRICE_ID?: string;
}

export type PlanPriceIds = Record<PaidTier, Record<BillingInterval, string>>;

export type PriceTiers = { kind: "set"; tiers: ReadonlyMap<string, PaidTier> } | { kind: "unset" };

export interface PlanOffer {
  tier: PaidTier;
  name: string;
  limitsText: string | null;
  priceText: string;
}

export const TIER_NAMES: Record<Tier, string> = {
  [Tier.Free]: "Free",
  [Tier.Plus]: "Plus",
  [Tier.Pro]: "Pro",
};

export const PRICE_TEXT: Record<PaidTier, Record<BillingInterval, string>> = {
  [Tier.Plus]: { [BillingInterval.Monthly]: "US$3.99 a month", [BillingInterval.Yearly]: "US$39.99 a year" },
  [Tier.Pro]: { [BillingInterval.Monthly]: "US$12.99 a month", [BillingInterval.Yearly]: "US$129.99 a year" },
};

const PRICE_ID_NAMES: Record<PaidTier, Record<BillingInterval, keyof PlanPriceEnv>> = {
  [Tier.Plus]: { [BillingInterval.Monthly]: "PADDLE_PLUS_MONTHLY_PRICE_ID", [BillingInterval.Yearly]: "PADDLE_PLUS_YEARLY_PRICE_ID" },
  [Tier.Pro]: { [BillingInterval.Monthly]: "PADDLE_PRO_MONTHLY_PRICE_ID", [BillingInterval.Yearly]: "PADDLE_PRO_YEARLY_PRICE_ID" },
};

export const PRICE_ID = /^pri_[0-9a-z]{20,64}$/;

const COUNT = new Intl.NumberFormat("en-GB");

export function parsePlanPriceIds(env: PlanPriceEnv): PlanPriceIds | null {
  const names = PAID_TIERS.flatMap((tier) => Object.values(PRICE_ID_NAMES[tier]));
  const ids = names.map((name) => env[name]);
  if (ids.every((id) => id === undefined)) return null;
  if (!ids.every((id) => id !== undefined && PRICE_ID.test(id)) || new Set(ids).size !== ids.length) {
    console.warn("Plan price ids unreadable; checkout stays closed and paid events change nothing");
    return null;
  }
  const toIntervalIds = (tier: PaidTier) => ({
    [BillingInterval.Monthly]: env[PRICE_ID_NAMES[tier][BillingInterval.Monthly]]!,
    [BillingInterval.Yearly]: env[PRICE_ID_NAMES[tier][BillingInterval.Yearly]]!,
  });
  return { [Tier.Plus]: toIntervalIds(Tier.Plus), [Tier.Pro]: toIntervalIds(Tier.Pro) };
}

export function parsePriceTiers(env: PlanPriceEnv): PriceTiers {
  const priceIds = parsePlanPriceIds(env);
  if (priceIds === null) return { kind: "unset" };
  return { kind: "set", tiers: new Map(PAID_TIERS.flatMap((tier) => Object.values(priceIds[tier]).map((id) => [id, tier] as const))) };
}

export interface BuyButton {
  buttonId: string;
  priceId: string;
}

export function toBuyButtonId(tier: PaidTier, interval: BillingInterval): string {
  return `buy-${tier}-${interval}`;
}

export function listBuyButtons(priceIds: PlanPriceIds): BuyButton[] {
  return PAID_TIERS.flatMap((tier) => Object.values(BillingInterval).map((interval) => ({ buttonId: toBuyButtonId(tier, interval), priceId: priceIds[tier][interval] })));
}

export function toPlanPriceText(tier: PaidTier): string {
  return `${PRICE_TEXT[tier][BillingInterval.Monthly]} or ${PRICE_TEXT[tier][BillingInterval.Yearly]}`;
}

export function toLimitsText(limits: FairUseLimits): string {
  return `${COUNT.format(limits.requestsPerDay)} calls a day and ${COUNT.format(limits.bytesPerMonth / BYTES_PER_GB)} GB of data a month`;
}

export function listPlanOffers(env: TierEnv): PlanOffer[] {
  return PAID_TIERS.map((tier) => {
    const limits = parsePaidLimits(tier, env);
    return { tier, name: TIER_NAMES[tier], limitsText: limits.kind === "set" ? toLimitsText(limits.limits) : null, priceText: toPlanPriceText(tier) };
  });
}
