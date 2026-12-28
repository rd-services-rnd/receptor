import { useCallback, useEffect, useState } from "preact/hooks";
import { ApiPath, type PlansReply, type Usage } from "../../../src/api/owner-api.ts";
import { getFromRelay } from "../api/owner-client.ts";
import { useOwner } from "../app/owner-context.ts";
import { Page } from "../app/page.tsx";
import { toReadFailureText } from "../commands/failed-answer.ts";
import { Button } from "../controls/button.tsx";
import { Alert, Panel, Skeleton } from "../controls/panel.tsx";
import { Tone } from "../controls/tone.ts";
import { MeterStat } from "../usage/account-stats.tsx";
import { LimitAlert } from "../usage/limit-alert.tsx";
import { toCallsMeter, toDataMeter } from "../usage/usage-text.ts";
import { PlanTable } from "./plan-table.tsx";

type PlansState = { kind: "reading" } | { kind: "failed"; text: string } | { kind: "read"; plans: PlansReply };

function withCurrentPlan(plans: PlansReply, { planName, limits }: Usage): PlansReply {
  if (planName === null || plans.offers.some(({ tier }) => tier === plans.current)) return plans;
  return { ...plans, offers: [{ tier: plans.current, name: planName, limits, prices: [] }, ...plans.offers] };
}

function Plans({ usage }: { usage: Usage }) {
  const [state, setState] = useState<PlansState>({ kind: "reading" });
  const read = useCallback(async () => {
    const answer = await getFromRelay<PlansReply>(ApiPath.Plans);
    setState(answer.kind === "answered" ? { kind: "read", plans: answer.value } : { kind: "failed", text: toReadFailureText(answer) });
  }, []);
  useEffect(() => void read(), [read]);
  switch (state.kind) {
    case "reading": return <Panel title="Plans"><Skeleton rows={4} label="Reading the plans" /></Panel>;
    case "failed": return <Alert tone={Tone.Attention} title="The plans couldn't be read." acts={<Button onPress={() => void read()}>Try again</Button>}><p>{state.text}</p></Alert>;
    case "read": return <PlanTable plans={withCurrentPlan(state.plans, usage)} />;
  }
}

export function PlanPage() {
  const { overview: { usage, hasPlans } } = useOwner();
  return (
    <Page title={hasPlans ? "Usage and plan" : "Usage"}>
      <div class="content">
        <LimitAlert hasPlanLink={false} />
        <dl class="stats two"><MeterStat title="Calls today" meter={toCallsMeter(usage)} /><MeterStat title="Data this month" meter={toDataMeter(usage)} /></dl>
        <p class="note">Every agent and phone on your account counts towards these. A call is one request from an agent to a phone.</p>
        {hasPlans && <Plans usage={usage} />}
      </div>
    </Page>
  );
}
