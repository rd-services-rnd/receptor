import { useCallback, useEffect, useState } from "preact/hooks";
import { ApiPath, type ClearPhoneRequest, type Phone, type PhoneHistoryReply } from "../../../src/api/owner-api.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import { getFromRelay, sendCommand } from "../api/owner-client.ts";
import { useOwner } from "../app/owner-context.ts";
import { toFailedNotice, toReadFailureText } from "../commands/failed-answer.ts";
import { Button } from "../controls/button.tsx";
import { Alert, Empty, Panel, Skeleton } from "../controls/panel.tsx";
import { toCountText } from "../controls/plain-list.ts";
import { Time, TimeForm } from "../controls/time.tsx";
import { Tone } from "../controls/tone.ts";
import { toPhoneHistoryPath } from "../phones/phone-paths.ts";
import { countRefusals, listRefusals } from "../phones/phone-state.ts";
import { listNewestFirst, toHistoryLine } from "./history-text.ts";

const CLEARED_TITLES: Record<ClearPhoneRequest["what"], string> = { refusals: "Cleared the refused calls.", history: "Cleared the connection history." };

function ClearButton({ phone, what, onCleared }: { phone: Phone; what: ClearPhoneRequest["what"]; onCleared: () => Promise<void> }) {
  const { say } = useOwner();
  const [isBusy, setIsBusy] = useState(false);
  const clear = async () => {
    setIsBusy(true);
    const answer = await sendCommand(ApiPath.ClearPhone, { phoneId: phone.id, what });
    if (answer.kind === "answered") await onCleared();
    say(answer.kind === "answered" ? { tone: Tone.Good, title: CLEARED_TITLES[what], lines: [] } : toFailedNotice(answer));
    setIsBusy(false);
  };
  return <Button label={what === "history" ? "Clear connection history" : "Clear refused calls"} isBusy={isBusy} onPress={() => void clear()}>Clear</Button>;
}

function RefusedCalls({ phone }: { phone: Phone }) {
  const { refresh } = useOwner();
  const refusals = listRefusals(phone).filter(({ count }) => count > 0);
  const clear = countRefusals(phone) > 0 ? <ClearButton phone={phone} what="refusals" onCleared={refresh} /> : undefined;
  return (
    <Panel title="Refused calls" about="Calls that never reached the phone" end={clear}>
      {refusals.length === 0 ? <Empty><p>No refused calls since you last cleared them.</p></Empty> : (
        <table class="table">
          <caption class="unseen">Refused calls by reason</caption>
          <thead><tr><th scope="col">Reason</th><th scope="col">Latest</th><th class="num" scope="col">Calls</th></tr></thead>
          <tbody>{refusals.map(({ kind, label, latestMs, count }) => <tr key={kind}><td>{label}</td><td class="when"><Time atMs={latestMs} /></td><td class="num">{toCountText(count)}</td></tr>)}</tbody>
        </table>
      )}
    </Panel>
  );
}

type HistoryState = { kind: "reading" } | { kind: "failed"; text: string } | { kind: "read"; records: PhoneHistoryReply["records"] };

export function HistoryTab({ phone }: { phone: Phone }) {
  const [state, setState] = useState<HistoryState>({ kind: "reading" });
  const read = useCallback(async () => {
    const answer = await getFromRelay<PhoneHistoryReply>(toPhoneHistoryPath(phone.id));
    setState(answer.kind === "answered" ? { kind: "read", records: listNewestFirst(answer.value.records) } : { kind: "failed", text: toReadFailureText(answer) });
  }, [phone.id]);
  useEffect(() => void read(), [read]);
  const records = state.kind === "read" ? state.records : [];
  return (
    <div class="content">
      <Panel title="Connection history" about="Slow and failed requests, and times the phone disconnected" end={records.length > 0 ? <ClearButton phone={phone} what="history" onCleared={read} /> : undefined} foot="Kept for 7 days.">
        {state.kind === "reading" && <Skeleton rows={5} label={`Reading the connection history of ${toPhoneName(phone)}`} />}
        {state.kind === "failed" && <div class="panel-pad"><Alert tone={Tone.Attention} title="The connection history couldn't be read." acts={<Button onPress={() => void read()}>Try again</Button>}><p>{state.text}</p></Alert></div>}
        {state.kind === "read" && records.length === 0 && <Empty><p>No slow or failed requests in the last 7 days.</p></Empty>}
        {records.length > 0 && (
          <div class="table-box">
            <table class="table">
              <caption class="unseen">Connection history, newest first</caption>
              <thead><tr><th scope="col">Time</th><th scope="col">What happened</th><th class="wide" scope="col">Type</th><th class="wide" scope="col">Lasted</th></tr></thead>
              <tbody>{records.map((record, at) => {
                const { what, purpose, lasted } = toHistoryLine(record);
                return <tr key={`${record.atMs}-${at}`}><td class="when time-cell"><Time atMs={record.atMs} form={TimeForm.Moment} /></td><td>{what}<span class="sub fold">{purpose} · {lasted}</span></td><td class="wide">{purpose}</td><td class="wide">{lasted}</td></tr>;
              })}</tbody>
            </table>
          </div>
        )}
      </Panel>
      <RefusedCalls phone={phone} />
    </div>
  );
}
