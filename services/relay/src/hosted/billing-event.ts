import type { BilledAccount } from "./billing-account.ts";
import type { TierChange } from "./tier-change.ts";
import type { PlanPriceEnv, PriceTiers } from "./plans.ts";

export type BillingEvent =
  | { kind: "change"; account: BilledAccount; change: TierChange }
  | { kind: "no-account" }
  | { kind: "unknown-price"; account: BilledAccount }
  | { kind: "prices-unset"; account: BilledAccount }
  | { kind: "ignored" }
  | { kind: "unreadable" };

export enum SignatureCheck {
  Valid = "valid",
  Bad = "bad",
  Expired = "expired",
}

export interface BillingVerifier {
  secretOf(env: BillingSecretEnv): string | undefined;
  priceTiersOf(env: PlanPriceEnv): PriceTiers;
  checkSignature(headers: Headers, rawBody: Uint8Array, secret: string, nowMs: number): Promise<SignatureCheck>;
  parseEvent(bodyText: string, priceTiers: PriceTiers): BillingEvent;
}

export interface BillingSecretEnv {
  PADDLE_WEBHOOK_SECRET?: string;
}
