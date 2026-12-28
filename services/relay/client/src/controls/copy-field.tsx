import { useEffect, useState } from "preact/hooks";
import { Button } from "./button.tsx";
import { IconName } from "./icon.tsx";

const COPIED_MS = 2_500;

enum CopyState {
  Ready = "Copy",
  Copied = "Copied",
  Failed = "Couldn't copy. Select the text instead.",
}

export function CopyField({ text, label }: { text: string; label: string }) {
  const [state, setState] = useState(CopyState.Ready);
  useEffect(() => {
    if (state !== CopyState.Copied) return;
    const timer = setTimeout(() => setState(CopyState.Ready), COPIED_MS);
    return () => clearTimeout(timer);
  }, [state]);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      setState(CopyState.Copied);
    } catch {
      console.warn("Copy failed");
      setState(CopyState.Failed);
    }
  };
  return (
    <div class="copy">
      <code class="copy-text">{text}</code>
      <Button icon={state === CopyState.Copied ? IconName.Check : IconName.Copy} label={`Copy ${label}`} onPress={() => void copy()}>{state === CopyState.Copied ? "Copied" : "Copy"}</Button>
      <span class={state === CopyState.Failed ? "note" : "unseen"} role="status">{state === CopyState.Ready ? "" : state}</span>
    </div>
  );
}
