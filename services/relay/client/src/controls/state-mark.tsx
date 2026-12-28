import { Icon, TONE_ICONS } from "./icon.tsx";
import { type StateText, Tone } from "./tone.ts";

export function StateMark({ tone, word }: StateText) {
  return <span class={`state ${tone}`}><Icon name={TONE_ICONS[tone]} />{word}</span>;
}

export function StateDot({ tone }: { tone: Tone }) {
  return <span class={tone === Tone.Good ? "dot on" : "dot"} aria-hidden="true" />;
}
