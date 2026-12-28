import type { JSX } from "preact";
import { Tone } from "./tone.ts";

export enum IconName {
  Overview = "overview",
  Agent = "agent",
  Usage = "usage",
  Settings = "settings",
  Plus = "plus",
  Good = "good",
  Problem = "problem",
  Attention = "attention",
  Quiet = "quiet",
  Pause = "pause",
  Power = "power",
  Edit = "edit",
  Refresh = "refresh",
  Search = "search",
  Menu = "menu",
  Close = "close",
  Back = "back",
  Copy = "copy",
  Check = "check",
}

const SHAPES: Record<IconName, JSX.Element> = {
  [IconName.Overview]: <><rect x="3" y="3" width="7" height="9" rx="1.5" /><rect x="14" y="3" width="7" height="5" rx="1.5" /><rect x="14" y="12" width="7" height="9" rx="1.5" /><rect x="3" y="16" width="7" height="5" rx="1.5" /></>,
  [IconName.Agent]: <><path d="M10 14a4 4 0 0 0 5.66 0l3-3a4 4 0 0 0-5.66-5.66l-1 1" /><path d="M14 10a4 4 0 0 0-5.66 0l-3 3a4 4 0 0 0 5.66 5.66l1-1" /></>,
  [IconName.Usage]: <path d="M4 20V10M10 20V4M16 20v-7M22 20H2" />,
  [IconName.Settings]: <><circle cx="12" cy="12" r="3" /><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1 7 17M17 7l2.1-2.1" /></>,
  [IconName.Plus]: <path d="M12 5v14M5 12h14" />,
  [IconName.Good]: <><circle cx="12" cy="12" r="9.5" /><path d="m7.5 12.5 3 3 6-6.5" /></>,
  [IconName.Problem]: <><circle cx="12" cy="12" r="9.5" /><path d="m5.3 5.3 13.4 13.4" /></>,
  [IconName.Attention]: <><path d="M12 3 2.5 20h19L12 3z" /><path d="M12 10v4.5M12 17.5v.1" /></>,
  [IconName.Quiet]: <><circle cx="12" cy="12" r="9.5" /><path d="M8 12h8" /></>,
  [IconName.Pause]: <><circle cx="12" cy="12" r="9.5" /><path d="M10 9v6M14 9v6" /></>,
  [IconName.Power]: <><path d="M12 3v8" /><path d="M6.3 6.8a8 8 0 1 0 11.4 0" /></>,
  [IconName.Edit]: <path d="M4 20h4L19 9l-4-4L4 16v4zM13 7l4 4" />,
  [IconName.Refresh]: <><path d="M20 11a8 8 0 1 0-2.3 5.7" /><path d="M20 4v7h-7" /></>,
  [IconName.Search]: <><circle cx="11" cy="11" r="7" /><path d="m20 20-4-4" /></>,
  [IconName.Menu]: <path d="M4 7h16M4 12h16M4 17h16" />,
  [IconName.Close]: <path d="M6 6l12 12M18 6 6 18" />,
  [IconName.Back]: <path d="M15 5l-7 7 7 7" />,
  [IconName.Copy]: <><rect x="9" y="9" width="11" height="11" rx="2" /><path d="M5 15V6a2 2 0 0 1 2-2h8" /></>,
  [IconName.Check]: <path d="m5 12.5 4.5 4.5L19 7.5" />,
};

export function Icon({ name }: { name: IconName }) {
  return <svg class="icon" viewBox="0 0 24 24" aria-hidden="true">{SHAPES[name]}</svg>;
}

export const TONE_ICONS: Record<Tone, IconName> = {
  [Tone.Good]: IconName.Good,
  [Tone.Attention]: IconName.Attention,
  [Tone.Problem]: IconName.Problem,
  [Tone.Quiet]: IconName.Quiet,
};
