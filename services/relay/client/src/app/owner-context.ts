import { type ComponentChildren, createContext } from "preact";
import { useContext } from "preact/hooks";
import type { Overview } from "../../../src/api/owner-api.ts";
import type { Tone } from "../controls/tone.ts";
import type { TimeStyle } from "../time/time-text.ts";

export interface Notice {
  tone: Tone;
  title: string;
  lines: string[];
}

export interface Question {
  title: string;
  body: ComponentChildren;
  confirmLabel: string;
  busyLabel: string;
  isDestructive: boolean;
  onConfirm: () => Promise<Notice>;
}

export interface Owner {
  overview: Overview;
  isOutOfDate: boolean;
  nowMs: number;
  style: TimeStyle;
  refresh: () => Promise<void>;
  say: (notice: Notice | null) => void;
  askFirst: (question: Question) => void;
}

export const OwnerContext = createContext<Owner | null>(null);

export function useOwner(): Owner {
  const owner = useContext(OwnerContext);
  if (owner === null) throw new Error("The overview hasn't been read yet");
  return owner;
}
