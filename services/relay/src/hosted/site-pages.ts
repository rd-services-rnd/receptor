import { type CheckoutState, listCheckoutPolicy, type PlanConfig } from "./checkout.ts";
import { FAIR_USE } from "../usage/limits.ts";
import { buildPage, toScriptString } from "../owner/owner-pages.ts";
import { buildPaddleScriptTag, buildPlanSection, PLAN_STYLE } from "./plan-section.ts";
import { PLAN_SCRIPT } from "./plan-script.ts";
import { buildSiteBlocks, buildSiteLinks, type SiteBlock, type SiteLink } from "./site-document.ts";
import { PRICING_PATH, PRIVACY_PATH, TERMS_PATH } from "./site-path.ts";
import type { Tier } from "../usage/tier.ts";
import { type PlanOffer, toLimitsText } from "./plans.ts";

const PAGE_FONT = "font:16px/1.5 system-ui,sans-serif";
const LIGHT_COLOURS = "color:#222;background:#fafafa";
const DARK_COLOURS = "color:#eee;background:#111";

const SITE_STYLE = `body{${PAGE_FONT};max-width:44rem;margin:2rem auto;padding:0 1rem;${LIGHT_COLOURS}}
h1{font-size:1.6rem}h2{font-size:1.15rem;margin-top:1.6rem}nav{margin:2rem 0 1rem;color:#555}a{color:inherit}
.draft{border:1px solid #b60;border-radius:.4rem;padding:.6rem .8rem}
button{font:inherit;padding:.3rem .9rem;border:1px solid #888;border-radius:.4rem;background:transparent;color:inherit;cursor:pointer}
.plan{border-top:1px solid #ddd}
@media(prefers-color-scheme:dark){body{${DARK_COLOURS}}nav{color:#aaa}.plan{border-color:#333}}${PLAN_STYLE}`;

export interface PricingView {
  checkout: CheckoutState;
  plan: PlanConfig;
  tier: Tier | null;
  offers: PlanOffer[];
  portalUrl: string | null;
  sourceUrl: string | null;
}

export function buildPricingPage(view: PricingView, nonce: string): Response {
  const isSignedIn = view.plan.checkout !== null;
  const section = buildPlanSection({ checkout: view.checkout, isSignedIn, offers: view.offers, portalUrl: view.portalUrl });
  const script = isSignedIn
    ? `${buildPaddleScriptTag(view.checkout, nonce)}<script nonce="${nonce}">${PLAN_SCRIPT}startPlan(${toScriptString(view.plan)}).show(${toScriptString(view.tier)});</script>`
    : "";
  const body = `<h1>Pricing</h1>\n${buildSiteBlocks(PRICING_BLOCKS)}\n${section}\n${script}${buildSiteLinks(listSiteLinks(view.sourceUrl))}`;
  return buildSitePage("Pricing", body, nonce, isSignedIn ? listCheckoutPolicyDirectives(view.checkout, nonce) : []);
}

const PRICING_BLOCKS: SiteBlock[] = [
  { kind: "heading", text: "Free" },
  { kind: "text", text: `Free, under fair use: ${toLimitsText(FAIR_USE)} for each account.` },
  { kind: "text", text: "Over a limit, agents are asked to try again after it resets. Days and months are counted in UTC." },
];

function listSiteLinks(sourceUrl: string | null): SiteLink[] {
  const links = [{ text: "Pricing", href: PRICING_PATH }, { text: "Terms", href: TERMS_PATH }, { text: "Privacy", href: PRIVACY_PATH }];
  return sourceUrl === null ? links : [...links, { text: "Source code", href: sourceUrl }];
}

function listCheckoutPolicyDirectives(checkout: CheckoutState, nonce: string): string[] {
  const paddle = listCheckoutPolicy(checkout);
  return [
    ["script-src", `'nonce-${nonce}'`, ...paddle.scriptSrc].join(" "),
    ["frame-src", ...paddle.frameSrc].join(" "),
    ["connect-src", ...paddle.connectSrc].join(" "),
  ];
}

function buildSitePage(title: string, body: string, nonce: string, scriptDirectives: string[]): Response {
  const policy = ["default-src 'none'", `style-src 'nonce-${nonce}'`, ...scriptDirectives, "form-action 'none'", "frame-ancestors 'none'", "base-uri 'none'"].join("; ");
  return buildPage(200, title, body, { policy, style: SITE_STYLE, styleNonce: nonce, referrerPolicy: "no-referrer" });
}
