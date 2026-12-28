import { Tier } from "../usage/tier.ts";

export const PLAN_SCRIPT = String.raw`function startPlan(plan) {
  const FREE = "${Tier.Free}";
  const TEXT = {
    plan: "Your plan: ",
    noCheckout: "Checkout couldn't load. Reload the page.",
    completed: "Payment received. Your plan changes here once Paddle confirms it.",
  };
  const view = {
    section: document.getElementById("plan-section"),
    plan: document.getElementById("plan"),
    soon: document.getElementById("buy"),
    status: document.getElementById("checkout-status"),
    portal: document.getElementById("portal"),
  };
  const buys = (plan.checkout?.buys ?? [])
    .map(({ buttonId, priceId }) => ({ button: document.getElementById(buttonId), priceId }))
    .filter(({ button }) => button !== null);

  function openCheckout(priceId) {
    window.Paddle.Checkout.open({
      items: [{ priceId, quantity: 1 }],
      customData: plan.checkout.customData,
      settings: { displayMode: "overlay", locale: "en" },
    });
  }

  function startCheckout() {
    const paddle = window.Paddle;
    if (!paddle) {
      for (const { button } of buys) button.disabled = true;
      view.status.textContent = TEXT.noCheckout;
      return;
    }
    if (plan.checkout.environment === "sandbox") paddle.Environment.set(plan.checkout.environment);
    paddle.Initialize({
      token: plan.checkout.clientToken,
      eventCallback: (event) => { if (event?.name === "checkout.completed") view.status.textContent = TEXT.completed; },
    });
    for (const { button, priceId } of buys) button.addEventListener("click", () => openCheckout(priceId));
  }

  if (plan.checkout !== null && buys.length > 0) startCheckout();
  return {
    show(tier) {
      const isKnown = typeof tier === "string" && Object.hasOwn(plan.names, tier);
      const isFree = tier === FREE;
      view.section.hidden = !isKnown;
      view.plan.textContent = isKnown ? TEXT.plan + plan.names[tier] : "";
      if (view.soon !== null) view.soon.hidden = !isFree;
      for (const { button } of buys) button.hidden = !isFree;
      if (view.portal !== null) view.portal.hidden = !isKnown || isFree;
    },
  };
}
`;
