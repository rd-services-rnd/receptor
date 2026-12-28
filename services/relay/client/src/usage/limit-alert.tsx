import { PagePath } from "../../../src/api/owner-api.ts";
import { PageLink } from "../app/navigation.tsx";
import { useOwner } from "../app/owner-context.ts";
import { Alert } from "../controls/panel.tsx";
import { Tone } from "../controls/tone.ts";
import { findLimitNotice } from "./usage-text.ts";

export function LimitAlert({ hasPlanLink = true }: { hasPlanLink?: boolean }) {
  const { overview, nowMs, style } = useOwner();
  const notice = findLimitNotice(overview, nowMs, style);
  if (notice === null) return null;
  const plans = overview.hasPlans && hasPlanLink ? <PageLink to={PagePath.Plan} class="btn">See plans</PageLink> : undefined;
  return <Alert tone={Tone.Problem} title={notice.title} acts={plans}><p>{notice.text}</p></Alert>;
}
