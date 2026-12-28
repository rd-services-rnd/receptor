import type { ComponentChildren } from "preact";
import { useId } from "preact/hooks";
import { countUsedToday } from "../agents/agent-listing.ts";
import { useOwner } from "../app/owner-context.ts";
import { toCountText } from "../controls/plain-list.ts";
import { Time, TimeForm } from "../controls/time.tsx";
import { type Meter, toCallsMeter, toDataMeter } from "./usage-text.ts";

export function MeterStat({ title, meter }: { title: string; meter: Meter }) {
  const titleId = useId();
  return (
    <div class="stat">
      <dt id={titleId}>{title}</dt>
      <dd>
        <span class="value">{meter.usedText} <span class="limit">{meter.limitText}</span></span>
        {meter.limit !== null && <meter aria-labelledby={titleId} class={meter.used >= meter.limit ? "full" : undefined} min={0} max={meter.limit} value={Math.min(meter.used, meter.limit)} />}
        <span class="sub"><Time atMs={meter.resetAtMs} form={TimeForm.Reset} /></span>
      </dd>
    </div>
  );
}

function CountStat({ title, count, children }: { title: string; count: number; children: ComponentChildren }) {
  return <div class="stat"><dt>{title}</dt><dd><span class="value">{toCountText(count)}</span><span class="sub">{children}</span></dd></div>;
}

export function AccountStats() {
  const { overview: { usage, phones, agents, hasAgents } } = useOwner();
  const connected = phones.filter(({ isConnected }) => isConnected).length;
  const usedToday = countUsedToday(agents);
  return (
    <dl class="stats">
      <MeterStat title="Calls today" meter={toCallsMeter(usage)} />
      <MeterStat title="Data this month" meter={toDataMeter(usage)} />
      <CountStat title="Phones" count={phones.length}>{connected === phones.length ? "All connected" : `${connected} connected, ${phones.length - connected}\u00A0disconnected`}</CountStat>
      {hasAgents && <CountStat title="Account agents" count={agents.length}>{usedToday === 0 ? "None used today" : `${toCountText(usedToday)} used today`}</CountStat>}
    </dl>
  );
}
