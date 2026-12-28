import { type PageSources } from "../owner/owner-pages.ts";
import { type BillingAccountEnv, buildBilledAccountData } from "./billing-account.ts";
import { type GatewayEnv, isGatewayConfigured } from "../gateway/gateway-route.ts";
import { isEveryPaidLimitSet, type Tier, type TierEnv } from "../usage/tier.ts";
import { type BuyButton, listBuyButtons, parsePlanPriceIds, type PlanPriceEnv, type PlanPriceIds, TIER_NAMES } from "./plans.ts";

export interface CheckoutEnv extends GatewayEnv, TierEnv, BillingAccountEnv, PlanPriceEnv {
  CHECKOUT_ENABLED?: string;
  PADDLE_ENVIRONMENT?: string;
  PADDLE_CLIENT_TOKEN?: string;
  PADDLE_PORTAL_URL?: string;
}

export enum PaddleEnvironment {
  Production = "production",
  Sandbox = "sandbox",
}

interface PaddleHosts {
  clientToken: RegExp;
  checkoutFrame: string;
  checkoutService: string;
  portalHost: string;
}

export const PADDLE_JS_URL = "https://cdn.paddle.com/paddle/v2/paddle.js";

const PADDLE_HOSTS: Record<PaddleEnvironment, PaddleHosts> = {
  [PaddleEnvironment.Production]: {
    clientToken: /^live_[0-9a-z]{20,64}$/,
    checkoutFrame: "https://buy.paddle.com",
    checkoutService: "https://checkout-service.paddle.com",
    portalHost: "customer-portal.paddle.com",
  },
  [PaddleEnvironment.Sandbox]: {
    clientToken: /^test_[0-9a-z]{20,64}$/,
    checkoutFrame: "https://sandbox-buy.paddle.com",
    checkoutService: "https://sandbox-checkout-service.paddle.com",
    portalHost: "sandbox-customer-portal.paddle.com",
  },
};

export interface PaddleCheckout {
  environment: PaddleEnvironment;
  clientToken: string;
  priceIds: PlanPriceIds;
}

export type CheckoutState = { kind: "coming-soon" } | { kind: "open"; paddle: PaddleCheckout; accountKey: string };

export function parseCheckout(env: CheckoutEnv): CheckoutState {
  if (env.CHECKOUT_ENABLED !== "true") return { kind: "coming-soon" };
  const environment = parsePaddleEnvironment(env.PADDLE_ENVIRONMENT);
  const { PADDLE_CLIENT_TOKEN: clientToken, BILLING_ACCOUNT_KEY: accountKey } = env;
  const priceIds = parsePlanPriceIds(env);
  const isReady = environment !== null && !!clientToken && PADDLE_HOSTS[environment].clientToken.test(clientToken) && priceIds !== null
    && !!accountKey && isEveryPaidLimitSet(env) && isGatewayConfigured(env);
  if (!isReady) {
    console.warn("Checkout is on but not set up; the buy button says Coming soon");
    return { kind: "coming-soon" };
  }
  return { kind: "open", paddle: { environment, clientToken, priceIds }, accountKey };
}

function parsePaddleEnvironment(value: string | undefined): PaddleEnvironment | null {
  return value === PaddleEnvironment.Sandbox || value === PaddleEnvironment.Production ? value : null;
}

export function parsePortalUrl(env: CheckoutEnv): string | null {
  const environment = parsePaddleEnvironment(env.PADDLE_ENVIRONMENT);
  if (environment === null || !env.PADDLE_PORTAL_URL) return null;
  try {
    const url = new URL(env.PADDLE_PORTAL_URL);
    return url.protocol === "https:" && url.host === PADDLE_HOSTS[environment].portalHost ? url.toString() : null;
  } catch {
    console.warn("Paddle portal address unreadable");
    return null;
  }
}

export function listCheckoutPolicy(checkout: CheckoutState): PageSources {
  if (checkout.kind === "coming-soon") return { scriptSrc: [], frameSrc: [], connectSrc: [] };
  const hosts = PADDLE_HOSTS[checkout.paddle.environment];
  return { scriptSrc: [new URL(PADDLE_JS_URL).origin], frameSrc: [hosts.checkoutFrame], connectSrc: [hosts.checkoutService] };
}

export interface PlanConfig {
  names: Record<Tier, string>;
  checkout: { environment: PaddleEnvironment; clientToken: string; buys: BuyButton[]; customData: Record<string, string> } | null;
}

export async function buildPlanConfig(checkout: CheckoutState, accountId: string | null): Promise<PlanConfig> {
  if (checkout.kind === "coming-soon" || accountId === null) return { names: TIER_NAMES, checkout: null };
  const { environment, clientToken, priceIds } = checkout.paddle;
  const customData = await buildBilledAccountData(accountId, checkout.accountKey);
  return { names: TIER_NAMES, checkout: { environment, clientToken, buys: listBuyButtons(priceIds), customData } };
}
