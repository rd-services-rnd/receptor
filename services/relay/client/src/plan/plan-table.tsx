import { useEffect, useState } from "preact/hooks";
import { PagePath, type PlanOffer, type PlanPrice, type PlansReply } from "../../../src/api/owner-api.ts";
import { Button, ButtonLook } from "../controls/button.tsx";
import { FilterButtons } from "../controls/filters.tsx";
import { Panel } from "../controls/panel.tsx";
import { toCountText } from "../controls/plain-list.ts";
import { toVisible } from "../controls/visible-text.ts";
import { toGigabytes } from "../usage/usage-text.ts";
import { openCheckout, startPaddle } from "./paddle.ts";

const LOADED_PATH = location.pathname;

type Interval = PlanPrice["interval"];
const INTERVALS: readonly { key: Interval; label: string }[] = [{ key: "monthly", label: "Monthly" }, { key: "yearly", label: "Yearly" }];

enum CheckoutProgress {
  Loading = "loading",
  Ready = "ready",
  Failed = "Checkout couldn't load. Reload the page.",
  Paid = "Payment received. Your plan changes here once Paddle confirms it.",
}

function findPrice({ prices }: PlanOffer, interval: Interval): PlanPrice | null {
  return prices.find((price) => price.interval === interval) ?? null;
}

interface OfferProps {
  offer: PlanOffer;
  plans: PlansReply;
  interval: Interval;
  isReady: boolean;
}

function OfferAction({ offer, plans, interval, isReady }: OfferProps) {
  const { current, checkout, portalUrl } = plans;
  const price = findPrice(offer, interval);
  const isPaying = plans.offers.some(({ tier, prices }) => tier === current && prices.length > 0);
  if (offer.tier === current) return <span class="current">Your plan</span>;
  if (price === null) return null;
  if (isPaying) return portalUrl === null ? null : <span class="note">Change it with Paddle</span>;
  if (checkout === null || price.priceId === null) return <Button isDisabled>Coming soon</Button>;
  const { priceId } = price;
  return <Button look={ButtonLook.Ink} label={`Choose ${toVisible(offer.name)}`} isDisabled={!isReady} onPress={() => openCheckout(checkout, priceId)}>Choose {toVisible(offer.name)}</Button>;
}

function PlanColumn(props: OfferProps) {
  const { offer, plans, interval } = props;
  const price = findPrice(offer, interval);
  return (
    <li class={offer.tier === plans.current ? "plan-column current-plan" : "plan-column"}>
      <h3>{toVisible(offer.name)}</h3>
      <p class="price">{price === null ? "No charge" : toVisible(price.text)}</p>
      <dl class="plan-limits">
        <dt>Calls a day</dt><dd>{offer.limits === null ? "Not set" : toCountText(offer.limits.callsPerDay)}</dd>
        <dt>Data a month</dt><dd>{offer.limits === null ? "Not set" : `${toGigabytes(offer.limits.bytesPerMonth)} GB`}</dd>
      </dl>
      <div class="plan-act"><OfferAction {...props} /></div>
    </li>
  );
}

export function PlanTable({ plans }: { plans: PlansReply }) {
  const { offers, checkout, taxNote, portalUrl, current } = plans;
  const [interval, setInterval] = useState<Interval>("monthly");
  const [progress, setProgress] = useState(CheckoutProgress.Loading);
  useEffect(() => {
    if (checkout === null) return;
    if (LOADED_PATH !== PagePath.Plan) return location.reload();
    void startPaddle(checkout, () => setProgress(CheckoutProgress.Paid)).then((isStarted) => setProgress(isStarted ? CheckoutProgress.Ready : CheckoutProgress.Failed));
  }, []);
  const isPaid = offers.some(({ tier, prices }) => tier === current && prices.length > 0);
  const foot = (
    <>
      <span>{toVisible(taxNote)}</span>
      <span role="status">{progress === CheckoutProgress.Failed || progress === CheckoutProgress.Paid ? progress : ""}</span>
      {portalUrl !== null && isPaid && <a href={portalUrl} rel="noreferrer">Manage or cancel your subscription with Paddle</a>}
    </>
  );
  return (
    <Panel title="Plans" end={<FilterButtons label="Billing" choices={INTERVALS} chosen={interval} onChoose={setInterval} />} foot={foot}>
      <ul class="plan-columns">{offers.map((offer) => <PlanColumn key={offer.tier} offer={offer} plans={plans} interval={interval} isReady={progress !== CheckoutProgress.Loading && progress !== CheckoutProgress.Failed} />)}</ul>
    </Panel>
  );
}
