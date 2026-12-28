import { FAIR_USE, type FairUseLimits } from "./limits.ts";

export enum Tier {
  Free = "free",
  Plus = "plus",
  Pro = "pro",
}

export type PaidTier = Tier.Plus | Tier.Pro;

export const PAID_TIERS: readonly PaidTier[] = [Tier.Plus, Tier.Pro];

const TIERS_FROM_LOWEST: readonly Tier[] = [Tier.Free, ...PAID_TIERS];

export interface TierEnv {
  PLUS_REQUESTS_PER_DAY?: string;
  PLUS_BYTES_PER_MONTH?: string;
  PRO_REQUESTS_PER_DAY?: string;
  PRO_BYTES_PER_MONTH?: string;
}

const LIMIT_NAMES: Record<PaidTier, { requests: keyof TierEnv; bytes: keyof TierEnv }> = {
  [Tier.Plus]: { requests: "PLUS_REQUESTS_PER_DAY", bytes: "PLUS_BYTES_PER_MONTH" },
  [Tier.Pro]: { requests: "PRO_REQUESTS_PER_DAY", bytes: "PRO_BYTES_PER_MONTH" },
};

export type PaidLimits = { kind: "set"; limits: FairUseLimits } | { kind: "unset" };

const WHOLE_NUMBER = /^[1-9][0-9]{0,15}$/;

export function parsePaidLimits(tier: PaidTier, env: TierEnv): PaidLimits {
  const requests = env[LIMIT_NAMES[tier].requests];
  const bytes = env[LIMIT_NAMES[tier].bytes];
  if (!requests || !bytes) return { kind: "unset" };
  const limits = { requestsPerDay: Number(requests), bytesPerMonth: Number(bytes) };
  if (!WHOLE_NUMBER.test(requests) || !WHOLE_NUMBER.test(bytes) || !isAboveFree(limits)) {
    console.warn(`Paid limits unreadable for ${tier}; its accounts keep the free limits`);
    return { kind: "unset" };
  }
  return { kind: "set", limits };
}

export function isEveryPaidLimitSet(env: TierEnv): boolean {
  return PAID_TIERS.every((tier) => parsePaidLimits(tier, env).kind === "set");
}

function isAboveFree(limits: FairUseLimits): boolean {
  return Number.isSafeInteger(limits.bytesPerMonth) && limits.requestsPerDay > FAIR_USE.requestsPerDay && limits.bytesPerMonth > FAIR_USE.bytesPerMonth;
}

export function findTierLimits(tier: Tier, env: TierEnv): FairUseLimits {
  if (tier === Tier.Free) return FAIR_USE;
  const paid = parsePaidLimits(tier, env);
  return paid.kind === "set" ? paid.limits : FAIR_USE;
}

export function isTierAbove(tier: Tier, other: Tier): boolean {
  return TIERS_FROM_LOWEST.indexOf(tier) > TIERS_FROM_LOWEST.indexOf(other);
}

export function findHighestTier<T extends Tier>(tiers: readonly T[]): T | null {
  return tiers.reduce<T | null>((highest, tier) => (highest === null || isTierAbove(tier, highest) ? tier : highest), null);
}

export function toHighestTier(tiers: readonly Tier[]): Tier {
  return findHighestTier(tiers) ?? Tier.Free;
}

export function parseTier(value: unknown): Tier | null {
  return Object.values(Tier).find((tier) => tier === value) ?? null;
}
