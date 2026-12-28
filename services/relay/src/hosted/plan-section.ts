import { type CheckoutState, PADDLE_JS_URL } from "./checkout.ts";
import { escapeHtml } from "../owner/owner-pages.ts";
import { BillingInterval, type PlanOffer, PRICE_TEXT, toBuyButtonId } from "./plans.ts";

export const PLAN_STYLE = ".plan{margin-top:1rem}.plan h3{font-size:1em;margin:1rem 0 .25rem}button:disabled{cursor:default;opacity:.6}";

export const TAX_NOTE = "Prices include tax.";

export interface PlanSectionView {
  checkout: CheckoutState;
  isSignedIn: boolean;
  offers: PlanOffer[];
  portalUrl: string | null;
}

export function buildPlanSection({ checkout, isSignedIn, offers, portalUrl }: PlanSectionView): string {
  const portal = portalUrl === null ? "" : `<p id="portal" hidden><a href="${escapeHtml(portalUrl)}" rel="noreferrer">Manage or cancel your subscription with Paddle</a></p>`;
  const heading = isSignedIn ? '<h2 id="plan"></h2>' : "<h2>Paid plans</h2>";
  const isOpen = checkout.kind === "open" && isSignedIn;
  const offerList = offers.map((offer) => buildOffer(offer, isOpen)).join("");
  return `<section id="plan-section" class="plan"${isSignedIn ? " hidden" : ""}>${heading}${offerList}<p>${TAX_NOTE}</p>${buildBuyNote(checkout, isSignedIn)}<p id="checkout-status" role="status"></p>${portal}</section>`;
}

function buildOffer({ tier, name, limitsText, priceText }: PlanOffer, isOpen: boolean): string {
  const limits = limitsText === null ? "" : `<p>${limitsText}.</p>`;
  const buttons = isOpen
    ? `<p>${Object.values(BillingInterval).map((interval) => `<button id="${toBuyButtonId(tier, interval)}" type="button" hidden>${PRICE_TEXT[tier][interval]}</button>`).join(" ")}</p>`
    : `<p>${priceText}.</p>`;
  return `<h3>${name}</h3>${limits}${buttons}`;
}

function buildBuyNote(checkout: CheckoutState, isSignedIn: boolean): string {
  if (checkout.kind === "coming-soon") return `<button id="buy" type="button" disabled>Coming soon</button>`;
  return isSignedIn ? "" : `<p><a id="buy-sign-in" href="/">Sign in to choose a plan</a></p>`;
}

export function buildPaddleScriptTag(checkout: CheckoutState, nonce: string): string {
  return checkout.kind === "open" ? `<script nonce="${nonce}" src="${PADDLE_JS_URL}"></script>` : "";
}
