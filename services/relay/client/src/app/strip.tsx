import { useEffect, useState } from "preact/hooks";
import { Button, ButtonLook } from "../controls/button.tsx";
import { Icon, IconName, TONE_ICONS } from "../controls/icon.tsx";
import { Tone } from "../controls/tone.ts";
import { toClockText } from "../time/time-text.ts";
import { type Notice, useOwner } from "./owner-context.ts";

const GOOD_NOTICE_MS = 20_000;

export function NoticeStrip({ notice }: { notice: Notice | null }) {
  const { say } = useOwner();
  useEffect(() => {
    if (notice === null || notice.tone !== Tone.Good) return;
    const timer = setTimeout(() => say(null), GOOD_NOTICE_MS);
    return () => clearTimeout(timer);
  }, [notice]);
  return (
    <div role="status" class="strip-region">
      {notice !== null && (
        <div class={`strip ${notice.tone}`}>
          <Icon name={TONE_ICONS[notice.tone]} />
          <div class="strip-text"><p class="what">{notice.title}</p>{notice.lines.map((line) => <p key={line}>{line}</p>)}</div>
          <Button look={ButtonLook.Quiet} icon={IconName.Close} label="Dismiss" onPress={() => say(null)} />
        </div>
      )}
    </div>
  );
}

export function OutOfDateStrip() {
  const { overview, isOutOfDate, style, refresh } = useOwner();
  const [isBusy, setIsBusy] = useState(false);
  const tryAgain = async () => {
    setIsBusy(true);
    await refresh();
    setIsBusy(false);
  };
  return (
    <div role="status" class="strip-region">
      {isOutOfDate && (
        <div class={`strip ${Tone.Attention}`}>
          <Icon name={IconName.Attention} />
          <div class="strip-text"><p class="what">Out of date since {toClockText(overview.atMs, style)}.</p><p>No reply from Receptor. It keeps trying.</p></div>
          <Button isBusy={isBusy} onPress={() => void tryAgain()}>Try again</Button>
        </div>
      )}
    </div>
  );
}
